#include <jni.h>

#include <android/log.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <numeric>
#include <vector>

#include "api/audio/audio_processing.h"
#include "api/audio/audio_view.h"
#include "common_audio/resampler/include/push_resampler.h"

namespace {

constexpr char kTag[] = "EchoCancellerNative";
constexpr int kTargetSampleRate = 16000;
constexpr int kChannels = 1;
constexpr int kFrameSamples = 160;
constexpr int kMaxDelayMs = 500;

struct AecHandle {
  rtc::scoped_refptr<webrtc::AudioProcessing> apm;
  webrtc::StreamConfig stream_config{kTargetSampleRate, kChannels};
  webrtc::PushResampler<float> far_resampler;
  std::vector<float> far_source;
  std::vector<int16_t> far_frames;
  std::vector<float> resampled;
  size_t far_source_offset = 0;
  size_t far_frames_offset = 0;
  size_t far_block_src = 0;
  size_t far_block_dst = 0;
  int far_sample_rate = 0;
};

AecHandle* FromHandle(jlong handle) {
  return reinterpret_cast<AecHandle*>(handle);
}

int16_t FloatToPcm16(float sample) {
  const float clipped = std::clamp(sample, -1.0f, 1.0f);
  const float scaled = clipped * 32767.0f;
  return static_cast<int16_t>(std::lrintf(scaled));
}

void FeedReverseFrame(AecHandle* handle, const int16_t* frame) {
  int16_t processed[kFrameSamples];
  std::copy(frame, frame + kFrameSamples, processed);
  const int result = handle->apm->ProcessReverseStream(
      processed,
      handle->stream_config,
      handle->stream_config,
      processed);
  if (result != webrtc::AudioProcessing::kNoError) {
    __android_log_print(ANDROID_LOG_WARN, kTag,
                        "ProcessReverseStream failed: %d", result);
  }
}

void DrainFarFrames(AecHandle* handle) {
  while (handle->far_frames.size() - handle->far_frames_offset >= kFrameSamples) {
    FeedReverseFrame(handle, handle->far_frames.data() + handle->far_frames_offset);
    handle->far_frames_offset += kFrameSamples;
  }
  if (handle->far_frames_offset == handle->far_frames.size()) {
    handle->far_frames.clear();
    handle->far_frames_offset = 0;
  } else if (handle->far_frames_offset >= 4096) {
    handle->far_frames.erase(handle->far_frames.begin(),
                             handle->far_frames.begin() +
                                 static_cast<std::ptrdiff_t>(handle->far_frames_offset));
    handle->far_frames_offset = 0;
  }
}

void ConfigureFarResampler(AecHandle* handle, int input_sample_rate) {
  const int gcd = std::gcd(input_sample_rate, kTargetSampleRate);
  const size_t base_src = static_cast<size_t>(input_sample_rate / gcd);
  const size_t base_dst = static_cast<size_t>(kTargetSampleRate / gcd);
  const size_t multiplier =
      std::max<size_t>(1, (kFrameSamples + base_dst - 1) / base_dst);

  handle->far_sample_rate = input_sample_rate;
  handle->far_block_src = base_src * multiplier;
  handle->far_block_dst = base_dst * multiplier;
  handle->far_source.clear();
  handle->far_frames.clear();
  handle->far_source_offset = 0;
  handle->far_frames_offset = 0;
  handle->resampled.resize(handle->far_block_dst);
}

void ResampleAndQueueFarEnd(AecHandle* handle,
                            const float* input,
                            int input_size,
                            int input_sample_rate) {
  if (input_sample_rate <= 0 || input_size <= 0) {
    return;
  }

  if (handle->far_sample_rate != input_sample_rate) {
    ConfigureFarResampler(handle, input_sample_rate);
  }

  handle->far_source.insert(handle->far_source.end(), input, input + input_size);

  while (handle->far_block_src > 0 &&
         handle->far_source.size() - handle->far_source_offset >= handle->far_block_src) {
    // Use the InterleavedView overload (not MonoView): it calls the resampler's
    // internal EnsureInitialized() on first use, allocating resamplers_. The
    // MonoView overload assumes the resampler was pre-initialized (e.g. via the
    // sized ctor) and dereferences resamplers_[0] directly -> SIGSEGV on a
    // default-constructed PushResampler. Mono == 1 channel, so interleaving is a
    // no-op here.
    const int produced = handle->far_resampler.Resample(
        webrtc::InterleavedView<const float>(handle->far_source.data() +
                                                 handle->far_source_offset,
                                             handle->far_block_src,
                                             static_cast<size_t>(kChannels)),
        webrtc::InterleavedView<float>(handle->resampled.data(), handle->resampled.size(),
                                       static_cast<size_t>(kChannels)));
    if (produced <= 0) {
      break;
    }
    for (int i = 0; i < produced; ++i) {
      handle->far_frames.push_back(FloatToPcm16(handle->resampled[static_cast<size_t>(i)]));
    }
    handle->far_source_offset += handle->far_block_src;
    if (handle->far_source_offset == handle->far_source.size()) {
      handle->far_source.clear();
      handle->far_source_offset = 0;
    } else if (handle->far_source_offset >= 4096) {
      handle->far_source.erase(
          handle->far_source.begin(),
          handle->far_source.begin() +
              static_cast<std::ptrdiff_t>(handle->far_source_offset));
      handle->far_source_offset = 0;
    }
  }

  DrainFarFrames(handle);
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_translationapp_audio_EchoCanceller_00024Native_nativeCreate(
    JNIEnv*,
    jobject,
    jint sample_rate,
    jint channels) {
  if (sample_rate != kTargetSampleRate || channels != kChannels) {
    __android_log_print(ANDROID_LOG_ERROR, kTag,
                        "unsupported config sampleRate=%d channels=%d",
                        sample_rate, channels);
    return 0L;
  }

  auto handle = std::make_unique<AecHandle>();
  handle->apm = webrtc::AudioProcessingBuilder().Create();
  if (!handle->apm) {
    __android_log_print(ANDROID_LOG_ERROR, kTag, "AudioProcessing create failed");
    return 0L;
  }

  webrtc::AudioProcessing::Config config;
  config.echo_canceller.enabled = true;
  config.echo_canceller.mobile_mode = false;
  config.echo_canceller.enforce_high_pass_filtering = true;
  config.high_pass_filter.enabled = true;
  config.noise_suppression.enabled = true;
  config.noise_suppression.level =
      webrtc::AudioProcessing::Config::NoiseSuppression::kModerate;
  handle->apm->ApplyConfig(config);

  return reinterpret_cast<jlong>(handle.release());
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_translationapp_audio_EchoCanceller_00024Native_nativeProcessReverse(
    JNIEnv* env,
    jobject,
    jlong native_handle,
    jfloatArray pcm,
    jint sample_rate) {
  AecHandle* handle = FromHandle(native_handle);
  if (handle == nullptr || pcm == nullptr) {
    return;
  }

  const jsize length = env->GetArrayLength(pcm);
  if (length <= 0) {
    return;
  }

  jfloat* input = env->GetFloatArrayElements(pcm, nullptr);
  if (input == nullptr) {
    return;
  }
  ResampleAndQueueFarEnd(handle, input, length, sample_rate);
  env->ReleaseFloatArrayElements(pcm, input, JNI_ABORT);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_translationapp_audio_EchoCanceller_00024Native_nativeProcessCapture(
    JNIEnv* env,
    jobject,
    jlong native_handle,
    jshortArray pcm,
    jint sample_rate) {
  AecHandle* handle = FromHandle(native_handle);
  if (handle == nullptr || pcm == nullptr || sample_rate != kTargetSampleRate) {
    return;
  }

  const jsize length = env->GetArrayLength(pcm);
  if (length <= 0) {
    return;
  }

  jshort* samples = env->GetShortArrayElements(pcm, nullptr);
  if (samples == nullptr) {
    return;
  }

  for (size_t offset = 0; offset + kFrameSamples <= static_cast<size_t>(length);
       offset += kFrameSamples) {
    const int result = handle->apm->ProcessStream(
        reinterpret_cast<int16_t*>(samples) + offset,
        handle->stream_config,
        handle->stream_config,
        reinterpret_cast<int16_t*>(samples) + offset);
    if (result != webrtc::AudioProcessing::kNoError) {
      __android_log_print(ANDROID_LOG_WARN, kTag,
                          "ProcessStream failed: %d", result);
      break;
    }
  }
  env->ReleaseShortArrayElements(pcm, samples, 0);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_translationapp_audio_EchoCanceller_00024Native_nativeSetStreamDelayMs(
    JNIEnv*,
    jobject,
    jlong native_handle,
    jint delay_ms) {
  AecHandle* handle = FromHandle(native_handle);
  if (handle == nullptr) {
    return;
  }
  handle->apm->set_stream_delay_ms(std::clamp(static_cast<int>(delay_ms), 0, kMaxDelayMs));
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_translationapp_audio_EchoCanceller_00024Native_nativeClearFarEnd(
    JNIEnv*,
    jobject,
    jlong native_handle) {
  AecHandle* handle = FromHandle(native_handle);
  if (handle == nullptr) {
    return;
  }
  handle->far_source.clear();
  handle->far_frames.clear();
  handle->far_source_offset = 0;
  handle->far_frames_offset = 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_translationapp_audio_EchoCanceller_00024Native_nativeDestroy(
    JNIEnv*,
    jobject,
    jlong native_handle) {
  delete FromHandle(native_handle);
}
