# WebRTC Audio Processing

This directory contains the arm64 Android build of the freedesktop.org
`webrtc-audio-processing` fork used by `libaec.so`.

Source: https://gitlab.freedesktop.org/pulseaudio/webrtc-audio-processing

Build used for the checked-in static archive:

```bash
git clone --depth 1 https://gitlab.freedesktop.org/pulseaudio/webrtc-audio-processing.git /tmp/webrtc-audio-processing-fdo
python3 -m venv /tmp/meson-venv
/tmp/meson-venv/bin/pip install meson ninja
/tmp/meson-venv/bin/meson setup /tmp/webrtc-audio-processing-fdo-build /tmp/webrtc-audio-processing-fdo \
  --cross-file /tmp/android-arm64.ini \
  --prefix /tmp/webrtc-audio-processing-fdo-install \
  --default-library=static
/tmp/meson-venv/bin/meson compile -C /tmp/webrtc-audio-processing-fdo-build
/tmp/meson-venv/bin/meson install -C /tmp/webrtc-audio-processing-fdo-build
llvm-strip -g libwebrtc-audio-processing-2.a
```

The app build imports `lib/arm64-v8a/libwebrtc-audio-processing-2.a` from
`app/src/main/cpp/CMakeLists.txt` and emits `libaec.so`.
