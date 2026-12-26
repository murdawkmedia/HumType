#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."
 set -eu
 classes=$(mktemp -d)
 trap 'rm -rf -- "$classes"' EXIT

# The rules run through the same bridge as on the phone. Needs ../local-voice-text.
 [ -n "${SKIP_CARGO:-}" ] || (cd text-jni && cargo build --release --locked)

 src=app/src/main/java/com/murdawkmedia/humtype
 tests=app/src/test/java/com/murdawkmedia/humtype
 javac --release 17 -d "$classes" "$src"/core/*.java "$src"/recording/*.java \
 "$src"/asr/ModelManifest.java "$src"/asr/ModelStore.java "$src"/asr/HttpsModelDownloader.java \
 "$src"/asr/WavReader.java "$src"/asr/NativeInput.java "$src"/asr/TranscriptAssembler.java \
 "$tests"/core/*.java "$tests"/recording/*.java "$tests"/asr/*.java
 for class in core.CoreContractTest core.AppStyleTest core.TextPostProcessorTest recording.WavCaptureTest asr.WavReaderTest asr.ModelStoreTest asr.NativeInputTest asr.RecognitionPipelineTest; do
 java -ea -Djava.library.path=text-jni/target/release -cp "$classes" "com.murdawkmedia.humtype.$class"
 done
