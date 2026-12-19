#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."
 set -eu
 classes=$(mktemp -d)
 trap 'rm -rf -- "$classes"' EXIT

 src=app/src/main/java/com/murphy/localvoice
 tests=app/src/test/java/com/murphy/localvoice
 javac --release 17 -d "$classes" "$src"/core/*.java "$src"/recording/*.java \
 "$src"/asr/ModelManifest.java "$src"/asr/ModelStore.java "$src"/asr/HttpsModelDownloader.java \
 "$src"/asr/WavReader.java "$src"/asr/NativeInput.java "$src"/asr/TranscriptAssembler.java \
 "$tests"/core/*.java "$tests"/recording/*.java "$tests"/asr/*.java
 for class in core.CoreContractTest core.AppStyleTest core.HesitationCleanupTest core.TextPostProcessorTest recording.WavCaptureTest asr.WavReaderTest asr.ModelStoreTest asr.NativeInputTest asr.RecognitionPipelineTest; do
 java -ea -cp "$classes" "com.murphy.localvoice.$class"
 done
