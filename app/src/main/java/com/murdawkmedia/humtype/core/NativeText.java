package com.murdawkmedia.humtype.core;

/** The Rust text rules shared with Linux. See text-jni. */
final class NativeText {
  private NativeText() {}
  static final boolean LOADED = load();

  private static boolean load() {
    try {
      System.loadLibrary("local_voice_text");
      return true;
    } catch (LinkageError missing) {
      return false;
    }
  }

  /** UTF-8 in and out. Null means a rule failed and the original text should be used. */
  static native byte[] process(byte[] text, byte[] dictionary, boolean light, boolean corrections,
      boolean punctuation, boolean newlines, boolean dictionaryOnly);
}
