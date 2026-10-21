# Offline model and recognizer

Local Voice Android uses NVIDIA Parakeet TDT 0.6B v3 through sherpa-onnx
1.13.8. Setup downloads the model only when the user selects Download. Speech
recognition itself performs no network requests and has no cloud fallback.
The microphone closes before recognition; the app returns final text after
Stop. This is a non-streaming recognizer.

The model is separate from other apps. Files are stored under
Android's private, backup-excluded `no_backup/asr-models/` directory. The APK
contains the native runtime; it does not contain the model weights.

## Exact assets

Model repository:
[csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8](https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/tree/2bda32ec70b097a55adaa07d9a7173915b43cc78).
Revision: `2bda32ec70b097a55adaa07d9a7173915b43cc78`.
The manifest uses `https://huggingface.co/…/resolve/<revision>/<filename>`.

| File | Bytes | SHA-256 |
| --- | ---: | --- |
| decoder.int8.onnx | 11,845,275 | `179e50c43d1a9de79c8a24149a2f9bac6eb5981823f2a2ed88d655b24248db4e` |
| encoder.int8.onnx | 652,184,281 | `acfc2b4456377e15d04f0243af540b7fe7c992f8d898d751cf134c3a55fd2247` |
| joiner.int8.onnx | 6,355,277 | `3164c13fc2821009440d20fcb5fdc78bff28b4db2f8d0f0b329101719c0948b3` |
| tokens.txt | 93,939 | `d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d` |

Total download: **670,478,772 bytes**, approximately 640 MiB. Setup requires
that amount plus 64 MiB free. Repair stages a new copy while retaining the
existing model until the replacement verifies.

Runtime AAR: `app/libs/sherpa-onnx-1.13.8.aar`.
SHA-256: `633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96`.
The Java adapter uses the AAR's Kotlin configuration classes; the app also
needs a compatible Kotlin standard library at runtime.

## Installation and verification

The installer rejects a symlink at the model parent, model directory, lock or
asset path. Parent validation runs before directory/lock creation and during
readiness and hash verification. It uses a process-wide file lock and serial
HTTPS downloads.
Redirects remain HTTPS, with at most five followed redirects. Connection and
read waits are limited to 20 and 30 seconds; the installation has a 45-minute
elapsed-time limit checked between I/O operations. A pending socket read may
therefore extend the deadline by its read timeout.

Every file is bounded by its pinned length, checked against SHA-256 and synced
in a private staging directory. All four files are rechecked before a synced
ready marker is atomically renamed and the directory is atomically promoted.
An exception removes that attempt's staging assets. Existing verified models
are kept and do not download again. No partial file or unchecked model is
activated. A process kill can leave an inactive staging directory; it is not
recognized as a ready model.

`ModelRepository.isReady()` reads the small exact marker and file sizes for
UI updates. It deliberately does not hash 640 MiB on the main thread.
`LocalRecognizer` rechecks every full file hash on its worker thread before
creating the native recognizer. A corrupted model produces a recoverable
failure; it never triggers an implicit repair download.

## Audio and inference bounds

The WAV reader accepts finalized little-endian RIFF/WAVE with a standard
16-byte PCM format chunk: mono, 16 kHz, signed PCM16, correct byte rate and
alignment, one nonempty data chunk and exact RIFF/file lengths. It rejects
truncation, duplicate format/data chunks and malformed chunk lengths. Metadata
is bounded by the file ceiling and 4,096 chunks. PCM is limited to **600 seconds
or 19,200,000 bytes**.

CPU inference uses two threads, greedy search and `nemo_transducer`. Input to
each native stream is at most twenty seconds. A chunk shorter than one second
is padded with silence to provide enough native feature frames; the saved
recording is unchanged. For long recordings, the reader
prefers a quiet 100 ms window in seconds 15–20; it preserves every sample and
uses no overlapping audio. Each stream is released after its decode, including
failure paths. Final chunk text is trimmed and joined with spaces.

These are independent non-streaming chunks. Continuous speech can cross a
forced boundary and lose context or split a word. Quiet splitting reduces that
risk; it is not a VAD model and cannot guarantee sentence boundaries. There is
no claim of live partial text or phone memory/performance qualification.
Cancellation is checked before and after each chunk. An active native decode
finishes its current chunk before cancellation can be observed. WAVs are read
without modification; the controller owns saved-result and audio cleanup.
No audio, transcript or editor content is logged by the ASR package.

## Attribution

**NVIDIA Parakeet TDT 0.6B v3**, by NVIDIA, is used under
[Creative Commons Attribution 4.0 International](https://creativecommons.org/licenses/by/4.0/).
The [original model card](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3)
identifies that license. This app uses an ONNX conversion and INT8 quantization
provided by csukuangfj and the sherpa-onnx project; the original weights are not
modified by this app. Model names identify their source and imply no endorsement.

**sherpa-onnx**, by the sherpa-onnx contributors, is used under
[Apache License 2.0](https://github.com/k2-fsa/sherpa-onnx/blob/v1.13.8/LICENSE).
Retain the complete Apache license and applicable bundled third-party notices
with any APK delivery. The AAR itself has no LICENSE/NOTICE entry, so its mere
presence does not provide a recipient with those notices.

The configuration follows the upstream
[NeMo transducer documentation](https://k2-fsa.github.io/sherpa/onnx/pretrained_models/offline-transducer/nemo-transducer-models.html).
In sherpa-onnx 1.13.8, the
[NeMo implementation](https://github.com/k2-fsa/sherpa-onnx/blob/v1.13.8/sherpa-onnx/csrc/offline-recognizer-transducer-nemo-impl.h)
also reads the encoder's feature dimension and normalization metadata.

## Verification recorded 2026-10-20

Standalone generated-fixture tests ran in a read-only, network-disabled Docker
container using the existing `eclipse-temurin:17-jdk` image, one CPU, 256 MiB RAM
and a 64 MiB temporary filesystem. Production ASR classes compile with `javac`
against Android SDK 37 and the pinned AAR's extracted `classes.jar`.

- `WavReaderTest`: valid PCM, malformed headers and lengths, ten-minute ceiling,
  bounded native input, quiet splits, metadata padding and transcript joining.
- `ModelStoreTest`: real small-file staging, valid install, same-size corruption,
  failed and oversized downloads, hashes, length headers, capacity boundaries,
  unknown content length, source closure, cancellation, lock and path guards.
- `NativeInputTest`: short input padding with unchanged original samples,
  minimum feature frames and maximum native input length.
- `RecognitionPipelineTest`: bounded decoding and final assembly, empty chunks,
  decoder failure, preserved audio and cancellation before/after decode.

Each test group was observed failing before its behavior was implemented and
then passing. Subsequent Android17/API37.0 emulator integration, with16KiB pages
and external networking disabled, exercised the actual pinned JNI recognizer on
generated6-second speech, a24-second repeated fixture crossing the20-second native
chunk ceiling, and a0.1-second input for short-feature safety. All checks passed.
The three-input run including verification/load/inference took11.790 seconds on
x86_64; this is not Pixel latency or an accuracy benchmark. The final ARM64 APK’s
native bytes match the AAR and ELF/ZIP alignment checks pass. Physical ARM64 JNI,
Pixel memory/speed, microphone accuracy, and actual phone model download remain
device acceptance work. See ../CODEX-HANDOFF.md for evidence paths.
