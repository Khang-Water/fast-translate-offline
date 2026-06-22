# Streaming ASR Production Status

Date: 2026-06-06

## Scope

Production ASR is streaming-first and on-device. The app must not depend on network access for ASR.

## Runtime Path

- `MainActivity` uses `StreamingAsrSession` for microphone ASR.
- `AsrDemoActivity` uses `StreamingAsrSession` for microphone and WAV-file ASR.
- The removed `AsrFallbackPolicy` stub no longer exists because no production path used it.
- Optional offline recognizers are final-rescore helpers only; they do not replace streaming partial ASR.
- Production streaming assets live under `models/asr_streaming/*`; optional rescore assets live under `models/asr_offline/*` when installed.

## No-Network Evidence

Static app-source scan found no production matches for:

- `android.permission.INTERNET`
- `OkHttp`
- `Retrofit`
- `HttpURLConnection`
- `URLConnection`
- `Socket(`

Android smoke verification run after disabling emulator Wi-Fi and mobile data:

```text
StreamingAsrDeviceSmokeTest: OK (3 tests)
```

The smoke test covers EN asset WAV, VI asset WAV, and repeated EN runs using fresh streaming state.

APK asset listing confirmed the debug APK contained `assets/models/asr_streaming/*`. The rebuilt debug APK size was `601681711` bytes.

`ProductionAsrSurfaceTest` guards the main source set against reintroducing network dependencies.

## Benchmark Evidence

Latest full Android streaming benchmark with final-silence padding:

`benchmark/results/streaming_asr_android_300x2_padding_20260606_114952/summary.md`

Dataset: 300 EN + 300 VI local WAV samples, fed through `StreamingAsrSession` in 100 ms chunks.

| Split | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Avg inference RTF |
|---|---:|---:|---:|---:|---:|---:|
| ALL | 600 | 46 (7.7%) | 0.3341 | 0.2500 | 0.2912 | 0.1148 |
| EN | 300 | 46 (15.3%) | 0.4549 | 0.4000 | 0.3913 | 0.1259 |
| VI | 300 | 0 (0.0%) | 0.2134 | 0.1806 | 0.1911 | 0.1036 |

## EN Quality Risk

EN is functional but not production-quality across all tested domains. The failure pattern appears to be domain/model quality, not a streaming pipeline break.

LibriSpeech-like EN domains had no blank transcripts and low WER:

- `read_speech_clean`: avg WER `0.0709`
- `read_speech_other_harder`: avg WER `0.0997`

Out-of-domain EN had high blank rates:

- `multilingual_clean_validation`: 34/50 blank, avg WER `0.7879`
- `diverse_web_dirty_hard_validation`: 11/50 blank, avg WER `0.7380`

VI had 0/300 blank transcripts in the run.

Next EN improvement should be local model/domain A/B testing, not endpoint-only tuning.

## Verification

Commands verified:

```text
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.translationapp.feature_asr.*"
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
adb shell svc wifi disable
adb shell svc data disable
adb shell am instrument -w -r -e class com.example.translationapp.feature_asr.streaming.StreamingAsrDeviceSmokeTest com.example.translationapp.test/androidx.test.runner.AndroidJUnitRunner
```

All listed tests passed at the time this status was written.
