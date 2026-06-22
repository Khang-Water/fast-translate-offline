# Debug Crash Teaching Checklist

## Problem

- [x] App can launch, then the process disappears shortly after startup.
- [x] `adb logcat` did not show a normal Kotlin/Java `FATAL EXCEPTION`.
- [x] PID-scoped logcat showed Sherpa ONNX TTS warm-up running during startup.
- [x] Sherpa ONNX logged that the Vietnamese TTS model is missing `sample_rate` metadata.
- [x] A native library crash/abort may kill the process without being caught by `runCatching`.

## Branches Ruled In/Out

- [x] Launcher activity and manifest resolve correctly: `am start` returns `Status: ok`.
- [x] Build from current source succeeds with `assembleDebug`.
- [x] No `data_app_crash` or `SYSTEM_TOMBSTONE` entry was available on the device.
- [x] The risky startup branch is TTS warm-up, because it synthesizes audio immediately after `onCreate`.
- [x] MT and ASR turn-detector warm-up stay enabled because the observed log did not implicate them.

## Solution

- [x] `MainActivity` no longer calls `warmUpTtsInBackground()` during startup.
- [x] TTS is now lazy: it initializes/synthesizes only when audio is actually requested.
- [x] This avoids native TTS synthesis in the startup path, where an abort would close the whole app.
- [x] The fix is intentionally narrow and does not remove TTS functionality.
- [x] The post-speech path now skips native TTS synthesis for unstable VI/ZH voices.
- [x] The headphones toggle now prevents TTS synthesis, not only audio playback.
- [ ] Re-test on device after ADB reconnects: `VI->ZH` and `EN->VI` should still show translation text and should not crash.

## Why It Matters

- [ ] Startup paths should avoid optional heavyweight native work.
- [ ] `runCatching` protects Kotlin exceptions, not process-level native aborts.
- [ ] Lazy initialization improves launch stability and keeps failures closer to the user action that needs the feature.

## Check Understanding

- [ ] Explain why the absence of `FATAL EXCEPTION` changes the debugging path.
- [ ] Explain why adding more `try/catch` would not reliably fix this case.
- [ ] Explain why TTS lazy initialization is safer than startup warm-up here.
- [ ] Explain why disabling only `AudioSink` playback was not enough to stop a native TTS crash.
