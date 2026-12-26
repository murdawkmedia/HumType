package com.murdawkmedia.humtype.core;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.regex.Pattern;

/** Deterministic dictation cleanup. The rules themselves are shared with Linux. */
public final class TextPostProcessor {
  private TextPostProcessor() {}
  /** In UTF-8 bytes. Same upper bound as the shared rules. */
  public static final int RESULT_LIMIT = 256000;
  public record Options(CleanupLevel level, boolean backtrackEnabled, boolean punctuationEnabled,
      boolean allowNewlines, PersonalDictionary dictionary) {}
  /** Not cleaned means the rules could not run, and the text is the original wording. */
  public record Result(String text, boolean cleaned) {}

  /** An empty cleaned result means the speaker took back the whole dictation. */
  public static Result process(String raw, Options options) {
    return process(raw, options, false);
  }
  static Result dictionaryOnly(String raw, Options options) {
    return process(raw, options, true);
  }

  private static Result process(String raw, Options options, boolean dictionaryOnly) {
    byte[] text = !NativeText.LOADED ? null
        : NativeText.process(raw.getBytes(UTF_8), options.dictionary.toJson().getBytes(UTF_8),
            options.level == CleanupLevel.LIGHT, options.backtrackEnabled,
            options.punctuationEnabled, options.allowNewlines, dictionaryOnly);
    return text == null ? new Result(forDestination(raw, options.allowNewlines), false)
                        : new Result(new String(text, UTF_8), true);
  }

  private static final Pattern BREAK_RUN =
      Pattern.compile("[\\r\\n\\u000b\\f\\u0085\\u2028\\u2029]+");
  public static String forDestination(String text, boolean allowNewlines) {
    return allowNewlines ? text : BREAK_RUN.matcher(text).replaceAll(" ");
  }

  /** So a second dictation does not run into the first: “Done.Next”. */
  public static boolean needsSpaceAt(CharSequence text, int cursor) {
    if (text == null || cursor < 1 || cursor > text.length()) return false;
    char before = text.charAt(cursor - 1);
    return Character.isLetterOrDigit(before) || ".,!?;:)%”".indexOf(before) >= 0;
  }
  public static String withLeadingSpace(String text) {
    return text.isEmpty() || Character.isWhitespace(text.charAt(0))
        || ".,!?;:)%”".indexOf(text.charAt(0)) >= 0 ? text : " " + text;
  }
}
