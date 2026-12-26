package com.murdawkmedia.humtype.core;

import java.util.regex.Pattern;

/** Apply the preset of the original editor, even if focus changed during recognition. */
public final class AppStyleApplier {
  private AppStyleApplier() {}
  private static final Pattern ABBREVIATION = Pattern.compile(
      "\\b(?:dr|mr|mrs|ms|prof|sr|jr|st|etc|e\\.g|i\\.e|(?:[a-z]\\.)+[a-z])\\.\\z",
      Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final Pattern EARLIER_END = Pattern.compile("[.?!…][\"'”’)]*(?=\\s)|\\R");

  public static TextPostProcessor.Result process(String raw, TextPostProcessor.Options options,
      AppCategory category, AppStyleMode mode) {
    if (category == AppCategory.SENSITIVE)
      return new TextPostProcessor.Result(
          TextPostProcessor.forDestination(raw, options.allowNewlines()), true);
    if (category == AppCategory.CODE || mode == AppStyleMode.RAW)
      return TextPostProcessor.dictionaryOnly(raw, options);

    TextPostProcessor.Result result = TextPostProcessor.process(raw, options);
    return result.cleaned()
        ? new TextPostProcessor.Result(style(result.text(), options, category, mode), true) : result;
  }

  private static String style(String text, TextPostProcessor.Options options, AppCategory category,
      AppStyleMode mode) {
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
    if (options.dictionary().snippets().containsValue(text)) return text;
    return text.substring(0, text.length() - 1);
  }
}
