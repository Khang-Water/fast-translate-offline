# Engineering Challenges

This file keeps only hard-won integration notes that future maintainers are
likely to need.

## Dual ONNX Runtime In One APK

Problem: sherpa-onnx and `onnxruntime-android` both ship a native library named
`libonnxruntime.so`.

Android packages one `lib/<abi>/libonnxruntime.so`. If Gradle picks the wrong
copy, either sherpa ASR/TTS or ONNX Runtime MT crashes at runtime with an
`UnsatisfiedLinkError` around `OrtGetApiBase`.

Why version pinning did not fix it:

- sherpa uses the k2-fsa ONNX Runtime build
- MT uses Microsoft's Android ONNX Runtime build
- the exported symbol versioning differs
- one shared filename cannot satisfy both JNI stacks

Fix: `scripts/setup-libs.sh` patches sherpa's bundled runtime name from
`libonnxruntime.so` to `libort_sherpa.so`.

The patch is done by `scripts/patch-sherpa-onnxruntime.java`:

1. Open the sherpa AAR.
2. Rename `jni/<abi>/libonnxruntime.so` entries to `libort_sherpa.so`.
3. Patch matching `DT_SONAME` / `DT_NEEDED` strings in sherpa `.so` files.
4. Leave Microsoft's `libonnxruntime.so` for MT.

Result:

```text
sherpa ASR/TTS -> libort_sherpa.so
MT ONNX Runtime -> libonnxruntime.so
```

Run this after pulling setup changes:

```bash
bash scripts/setup-libs.sh
```

## MT Input Case

Vietnamese ASR may emit uppercase text. OPUS-MT tokenizers expect lower-case
Vietnamese more often than all-caps Vietnamese, so all-caps ASR output can
translate badly.

Fix: normalize safe all-caps source text before MT. See
`app/src/main/java/com/example/translationapp/pipeline/MtInputNormalizer.kt`.
