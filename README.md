# LocalVoice

Free, open source dictation for Android that never sends your voice anywhere.
A small mic button floats beside the keyboard in your other apps. Tap it, talk, tap again,
and the words go in at the cursor. It never presses Send.

**[Download the latest APK](https://github.com/murdawkmedia/LocalVoice/releases)** · Android 13+, 64-bit ARM ·
[Install steps](#install-and-use)

- **Offline.** Speech is recognized on the phone with NVIDIA's Parakeet v3. After the
  one-time model download (about 640 MiB) it works in airplane mode.
- **No account, ads, tracking or subscription.** Your keyboard stays as it is.
- **Cleans up as it goes.** Drops "um", handles "scratch that", formats amounts, dates
  and lists, and spells your names right through a personal dictionary.

This is an alpha. It is tested mostly on an emulator, so some phones and apps may
misbehave. Please [open an issue](https://github.com/murdawkmedia/LocalVoice/issues) with the app's name and the status shown at
the top of LocalVoice.

## How it behaves

Tap the mic to start and stop, or hold it while speaking. Wait for **Listening**.

The original recognition and processed transcript are saved together before
successful audio is removed. If the microphone is silenced or its route changes,
LocalVoice tries to transcribe at least half a second of valid audio for manual
Insert or Copy. Short or failed recordings stay private for Retry or Discard.
Prior plain-text results remain readable.

## Settings

- **Auto** uses Casual in recognized chat apps and Formal elsewhere. Casual drops
  the final period of a single sentence. Formal keeps it. **Raw** and recognized
  code apps use only dictionary replacements. App matching uses the package name
  at the start of dictation.
- The cleanup rules are the same Rust library the Linux setup uses. If they cannot
  run, you get the original wording and the status says so.
- **Off** keeps hesitations and spoken numbers. **Light** removes clear English
  hesitations and formats dates, amounts and short lists.
  Say “one pack two walk three drive” for bullets or “number one pack number
  two walk number three drive” for numbered steps.
- Both levels format spoken email addresses, “new line” and “new paragraph”.
- **Spoken punctuation** is off by default because the model already punctuates
  and “the trial period ends” should keep its word. Turn it on to say “comma” or
  “period”. “Remove the comma” stays literal either way.
- Single-line fields and editors with a Send action get
  spaces in place of line breaks, including when inserting an original.
- **Undo spoken corrections** works independently. “Meet Tuesday, actually,
  Wednesday” becomes “Meet Wednesday”. “Scratch that” removes the sentence before
  it. Taking back everything inserts nothing; **Insert original** still has it.
  Disable the setting to keep both attempts.
- **Personal dictionary** lets you add a replacement or tap an entry to remove
  it. Import merges a pasted Linux dictionary file, a flat map such as
  `{"local voice":"LocalVoice"}` or an array of `spoken`/`written` or `from`/`to` pairs.
  Matching ignores case and prefers the longest whole phrase. Entries stay local.
- **Shared dictionary** (off by default) uses the same dictionary file as your computer.
  Host the file at a private HTTPS address, paste the link and enter its password if it
  has one (HTTP Basic). The app checks it when
  opened and at most every 15 minutes while you dictate. It only downloads, keeps the last good
  copy offline, and your entries on the phone win. The link and password stay in
  the app's private storage.
- Words go in at the cursor by themselves, in the field where you started. Typing or
  moving the cursor while you speak is fine, and a half-typed word is kept. A space is
  added when the cursor sits right after a word or sentence.
- If you moved to another field or app, the button offers **Insert** (wherever you are
  now) and, for five seconds, **Copy**. The app marks copied text as sensitive.
- **Insert into a text field** and **Insert original** in the app put the text into the
  next text field you tap, once, within a minute.
- Pick a floating button size and opacity. Drag the mic to snap it to either
  edge. Tap **×** to cancel recording or transcription. A second tap within
  500 ms of starting cancels. After Stop or Cancel, wait 500 ms to start again.
- The button hides in password, number, phone and incognito fields, and in a
  curated list of banking, payment, password manager and authenticator apps.
  This list cannot cover every sensitive app.
- Model verification and loading start during recording. At nine minutes a
  double vibration and notification warn that one minute remains. At ten
  minutes recording stops and transcription starts automatically.

Meetings are not included.

## Install and use

Download the APK from [GitHub releases](https://github.com/murdawkmedia/LocalVoice/releases) on your phone and open it.
Android asks you to allow installs from your browser. Each release lists its SHA-256
and signing certificate if you want to check them.

1. Open LocalVoice and use the numbered setup controls for microphone/notification
   permission, the floating button and accessibility. Android may require **Allow
   restricted settings** in App info for a sideloaded app.
2. Explicitly download the separate verified offline model (about 640 MiB). No
   other app's model or settings are accessed. The model downloads only during setup.
3. Focus a normal text field and show your keyboard. Use the floating mic and wait
   for Listening. Stay in the field until the words appear.
4. Protected and password fields are refused. Nothing is sent.

After provisioning, dictation works without internet. The only later connection is the
optional shared dictionary link. The microphone closes before
recognition. There is no account, cloud fallback, telemetry, meeting recording,
audio-focus request, playback-volume change or Bluetooth-profile change.
Accessibility checks locally which field is focused and whether a space is needed.

## Build from source

Use JDK 21, Android SDK platform `android-37.0`, build-tools `36.0.0` and the pinned
Gradle wrapper. Java source targets 17. Fetch the pinned native runtime explicitly:

```bash
python3 tools/fetch-runtime.py
ANDROID_NDK_HOME=... ./tools/build-text.sh
./tools/test-core.sh
./gradlew --no-daemon --max-workers=1 :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

The text rules need [local-voice-text](https://github.com/murdawkmedia/local-voice-text) cloned beside this one, Rust 1.88 or
later with the `aarch64-linux-android` and `x86_64-linux-android` targets, and
NDK 28.2. `test-core.sh` runs them on your computer through the same bridge. After
changing Rust dependencies run `tools/rust-licenses.py`.

The fetch script verifies the official Sherpa-ONNX 1.13.8 AAR's exact size/SHA256 before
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

[Nostr hosts the primary source](https://gitworkshop.dev/npub17j3f7cuhcvjqnf7d80x6rt9hmkkhdguwg4l2th0h4qnhqketr63s6xakwv/relay.ngit.dev/local-voice-android) through ngit. GitHub mirrors it at
[murdawkmedia/LocalVoice](https://github.com/murdawkmedia/LocalVoice), formerly `local-voice-android`, and hosts the APKs.
The [Linux application](https://github.com/murdawkmedia/local-voice) is separate.
MIT applies to application source; dependency notices are in
`app/src/main/assets/licenses`. Sherpa-ONNX/ONNX Runtime/Kotlin retain their terms;
NVIDIA Parakeet weights use CC BY 4.0 and are not in the APK or source repository.
No signing keys, models, recordings, transcripts or developer-machine data are
included. This project is independent of Wispr Flow.
