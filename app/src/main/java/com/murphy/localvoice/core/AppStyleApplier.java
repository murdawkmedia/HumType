package com.murphy.localvoice.core;

import java.util.regex.Pattern;

/** Apply the preset of the original editor, even if focus changed during recognition. */
public final class AppStyleApplier {
  private AppStyleApplier() {}
  private static final Pattern ABBREVIATION = TextPostProcessor.regex(
      "\\b(?:dr|mr|mrs|ms|prof|sr|jr|st|etc|e\\.g|i\\.e|(?:[a-z]\\.)+[a-z])\\.\\z");
  private static final Pattern EARLIER_END = Pattern.compile("[.?!…][\"'”’)]*(?=\\s)|\\R");

  public static String process(String raw, TextPostProcessor.Options options,
      AppCategory category, AppStyleMode mode) {
    if (category == AppCategory.SENSITIVE)
      return TextPostProcessor.forDestination(raw, options.allowNewlines());
    if (category == AppCategory.CODE || mode == AppStyleMode.RAW)
      return TextPostProcessor.forDestination(
          options.dictionary().apply(raw), options.allowNewlines());

    String text = TextPostProcessor.process(raw, options);
    boolean casual = mode == AppStyleMode.CASUAL || (mode == AppStyleMode.AUTO
        && (category == AppCategory.PERSONAL_MESSAGE || category == AppCategory.WORK_MESSAGE));
    if (!casual || text.length() < 2 || !text.endsWith(".")) return text;
    char before = text.charAt(text.length() - 2);
    if (Character.isWhitespace(before) || ".?!…".indexOf(before) >= 0
        || EARLIER_END.matcher(text).find()
        || ABBREVIATION.matcher(text).region(Math.max(0, text.length() - 10), text.length()).find())
      return text;
    // Keep literal URL/email punctuation and verbatim dictionary endings.
    String last = text.substring(text.lastIndexOf(' ') + 1);
    if (last.contains("@") || last.contains("://")) return text;
    for (String value : options.dictionary().entries().values())
      if (value.endsWith(".") && text.endsWith(value)) return text;
    return text.substring(0, text.length() - 1);
  }
}
