# Local Voice Android

Offline floating-button dictation that keeps your existing keyboard. Tap the mic
to start/stop, or hold it while speaking. Wait for **Listening** before speaking.
Parakeet v3 transcribes on the device after Stop; text is inserted at the cursor
without pressing Send or Enter.

Version **0.1.0-alpha2** adds optional light English filler cleanup and a view of
original recognition. It removes clear um/uh and comma-delimited hesitation ah,
while preserving quoted text, code, URLs, acronyms and wording. Turn cleanup off for
verbatim dictation or other languages. The original and processed result are saved
together before successful audio is removed. Failed/interrupted audio stays private
for Retry or Discard. Prior plain-text results remain readable.

Android 13+ is required. Initial verification uses an Android 17 emulator with
16 KiB pages; physical device performance and editor compatibility need testing.
This is an alpha, not a claim of full Wispr Flow parity. Meetings are not included.

## Install and use

Use the [signed Nostr releases](https://gitworkshop.dev/npub17j3f7cuhcvjqnf7d80x6rt9hmkkhdguwg4l2th0h4qnhqketr63s6xakwv/relay.ngit.dev/local-voice-android-releases/releases) or the
[GitHub mirror releases](https://github.com/murdawkmedia/local-voice-android/releases).
Verify the published SHA256 and signing certificate before installing. If the
Blossom download is named `.bin`, rename it `.apk` before opening.

1. Open Local Voice and use the numbered setup controls for microphone/notification
   permission, the floating button and accessibility. Android may require **Allow
   restricted settings** in App info for a sideloaded app.
2. Explicitly download the separate verified offline model (about 640 MiB). No
   other app's model or settings are accessed. Downloads occur only during setup.
3. Focus a normal text field and show your keyboard. Use the floating mic and wait
   for Listening. Keep the field unchanged until recognition finishes.
4. If focus, cursor or draft changes, automatic insertion is skipped. Use explicit
   Insert or Copy. Protected/password fields are refused. Nothing is sent.

After provisioning, dictation works without internet. The microphone closes before
recognition. There is no account, cloud fallback, telemetry, meeting recording,
audio-focus request, playback-volume change or Bluetooth-profile change.
Accessibility examines eligible editor state locally to bind safe insertion.

## Build from source

Use JDK 21, Android SDK platform `android-37.0`, build-tools `36.0.0` and the pinned
Gradle wrapper. Java source targets 17. Fetch the pinned native runtime explicitly:

```bash
python3 tools/fetch-runtime.py
./tools/test-core.sh
./gradlew --no-daemon --max-workers=1 :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

The script verifies the official Sherpa-ONNX 1.13.8 AAR's exact size/SHA256 before
activation. It does not download speech weights. Runtime/model licenses and hashes
are in [model documentation](docs/MODEL.md).

Release builds are unsigned unless you provide your own private signing directory
through `LOCAL_VOICE_SIGNING_DIR`, containing `local-voice.jks` and `store-password`
(alias `localvoice`). Do not commit these files. Official updates retain their
existing certificate; a build signed by you is a separate installation identity.
For an ARM64-only release: `./gradlew -PlocalVoiceAbi=arm64-v8a :app:assembleRelease`.

Instrumentation requires an isolated disposable `ranchu` emulator and explicit
`localVoiceIsolatedEmulator=true`; it mutates that emulator's accessibility settings.
Never run this fixture against a personal phone. Native tests use generated speech.
The fixture/test APK does not ship in the release.

## Source and license

[Nostr hosts the primary source](https://gitworkshop.dev/npub17j3f7cuhcvjqnf7d80x6rt9hmkkhdguwg4l2th0h4qnhqketr63s6xakwv/relay.ngit.dev/local-voice-android) and signed releases. GitHub mirrors source at
[murdawkmedia/local-voice-android](https://github.com/murdawkmedia/local-voice-android).
The [Linux application](https://github.com/murdawkmedia/local-voice) is separate.
MIT applies to application source; dependency notices are in
`app/src/main/assets/licenses`. Sherpa-ONNX/ONNX Runtime/Kotlin retain their terms;
NVIDIA Parakeet weights use CC BY 4.0 and are not in the APK or source repository.
No signing keys, models, recordings, transcripts or developer-machine data are
included. This project is independent of Wispr Flow.
