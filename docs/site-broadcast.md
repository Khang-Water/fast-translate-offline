# Offline Site Broadcast

Construction-site mode uses one Nearby Connections `P2P_STAR` host and up to
eight worker phones. It needs no Internet connection, but Nearby may use
Bluetooth, BLE, and Wi-Fi Direct. Earbuds remain paired to each worker phone.

The speaking phone runs local ASR and sends finalized UTF-8 text. Each receiver
runs local MT and TTS for its selected EN, VI, or ZH output. Raw microphone audio
is never transmitted.

## Join and floor control

Workers choose a discovered session and compare Nearby authentication digits on
both phones. Host must approve each connection. Workers request push-to-talk
floor; host grants one 30-second lease. Only lease holder can broadcast text.

## Safety catalog

Free-form ASR/MT is not accepted as safety-command source. Safety buttons appear
only when `app/src/main/assets/site/safety_phrases.json` contains:

- non-empty `approvedBy` signed off by site safety owner;
- unique stable phrase IDs;
- reviewed EN, VI, and ZH text;
- reviewed WAV asset for every language.

Example schema:

```json
{
  "version": 1,
  "approvedBy": "Site safety owner and qualified translators",
  "phrases": [{
    "id": "APPROVED_ID",
    "text": {"EN": "...", "VI": "...", "ZH": "..."},
    "audio": {
      "EN": "site/safety_audio/en/APPROVED_ID.wav",
      "VI": "site/safety_audio/vi/APPROVED_ID.wav",
      "ZH": "site/safety_audio/zh/APPROVED_ID.wav"
    }
  }]
}
```

`:app:verifyRuntimeAssets` rejects approved catalogs with missing fields,
duplicate IDs, or missing audio. Empty/unapproved catalog is valid and keeps
safety controls disabled.

This feature is assistive. It does not replace certified alarms, radios,
evacuation signals, or site safety procedures.

## Emulator tests

Production APK remains ARM64-only. Build an x86_64 debug APK for Android
emulator testing with:

```bash
./gradlew assembleDebug assembleDebugAndroidTest -PsiteEmulatorAbi
```

Software AEC is intentionally absent from this emulator build because bundled
WebRTC APM static library is ARM64-only.

Single-device UI, advertising, ASR, MT, and TTS tests:

```bash
adb shell am instrument -w -r \
  -e class com.example.translationapp.site.SiteSessionDeviceSmokeTest \
  com.example.translationapp.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r \
  -e class com.example.translationapp.feature_asr.streaming.StreamingAsrDeviceSmokeTest \
  com.example.translationapp.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r \
  -e class com.example.translationapp.engine.OfflineRuntimeDeviceSmokeTest \
  com.example.translationapp.test/androidx.test.runner.AndroidJUnitRunner
```

Nearby discovery and connection can run with two API 35 emulators only when both
share one `netsimd` radio simulator. Start both emulator processes in the same
host/container, install app and test APK on ports 5554 and 5556, then run:

```bash
adb -s emulator-5554 shell am instrument -w -r \
  -e role host -e class com.example.translationapp.site.SiteNearbyTwoDeviceTest \
  com.example.translationapp.test/androidx.test.runner.AndroidJUnitRunner &
adb -s emulator-5556 shell am instrument -w -r \
  -e role worker -e class com.example.translationapp.site.SiteNearbyTwoDeviceTest \
  com.example.translationapp.test/androidx.test.runner.AndroidJUnitRunner &
wait
```

This covers discovery, matching authentication digits, connection, floor grant,
VI text transport, local EN MT/TTS, and `PLAYED` ACK. Physical phones remain
required for real RF range, interference, Bluetooth headsets, microphones, AEC,
battery, and safety-volume tests.
