#!/usr/bin/env bash
# Build the shared text rules for Android. Needs ../local-voice-text, Rust 1.88+
# with both Android targets, and ANDROID_NDK_HOME.
set -euo pipefail
cd -- "$(dirname -- "$0")/.."
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/aarch64-linux-android33-clang"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$bin/x86_64-linux-android33-clang"
for pair in aarch64-linux-android:arm64-v8a x86_64-linux-android:x86_64; do
  target=${pair%:*} abi=${pair#*:}
  (cd text-jni && cargo build --release --locked --target "$target")
  library=text-jni/target/$target/release/liblocal_voice_text.so
  # A device with 16 KiB pages refuses anything less.
  "$bin/llvm-readelf" -lW "$library" | awk '$1 == "LOAD" { n++; if ($NF != "0x4000") exit 1 } END { if (!n) exit 1 }' \
    || { echo "$abi library is not 16 KiB aligned" >&2; exit 1; }
  install -Dm755 "$library" "app/src/main/jniLibs/$abi/liblocal_voice_text.so"
done
