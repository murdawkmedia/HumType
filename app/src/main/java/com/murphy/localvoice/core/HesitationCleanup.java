package com.murphy.localvoice.core;

import java.util.*;
import java.util.regex.*;

/** Conservative English text pass; no model, paraphrasing or transcript logging. */
public final class HesitationCleanup {
  // Android rejects UNICODE_CHARACTER_CLASS. Spell out Unicode word characters
  // so Android ICU and the Java-only tests share the same literal boundaries.
  private static final String WORD_CHARS = "\\p{L}\\p{M}\\p{N}\\p{Pc}\\u200C\\u200D";
  private static final String WORD = "[" + WORD_CHARS + "]";
  private static final Pattern LITERALS = Pattern.compile(
      "```[\\s\\S]*?```|`[^`\\n]*`|\"[^\"\\n]*\"|“[^”]*”|‘[^’\\n]*’|"
          + "(?<!" + WORD + ")'[^'\\n]*'(?!" + WORD + ")|https?://[^\\s]+|[^\\s]+@[^\\s]+");
  private static final Pattern FILLERS = Pattern.compile(
      "(?<![" + WORD_CHARS + "./@\\\\'’\\-])(?:[Uu]m{1,3}|[Uu]h{1,3}|[Uu]hm{1,2}|ah{1,3})(?![" + WORD_CHARS + "/@\\\\'’\\-])");
  private static final Pattern FILENAME = Pattern.compile("^\\." + WORD);
  private static final Pattern BEFORE_COMMA = Pattern.compile(",[ \\t]*$");
  private static final Pattern AFTER_COMMA = Pattern.compile("^[ \\t]*,[ \\t]*" + WORD);
  private static final Pattern TRAILING = Pattern.compile("^[ \\t]*(?:,[ \\t]*)?");
  private static final Pattern SENTENCE_END = Pattern.compile("[.!?]\\s*$");
  private static final Pattern LETTERS = Pattern.compile("^\\p{L}+");
  private HesitationCleanup() {}

  public static String process(String original, boolean enabled) {
    if (!enabled) return original;
    List<int[]> protectedRanges = new ArrayList<>(), matches = new ArrayList<>();
    Matcher literal = LITERALS.matcher(original), filler = FILLERS.matcher(original);
    while (literal.find()) protectedRanges.add(new int[]{literal.start(), literal.end()});
    while (filler.find()) matches.add(new int[]{filler.start(), filler.end()});
    String text = original;
    for (int i = matches.size() - 1; i >= 0; i--) {
      int start = matches.get(i)[0], end = matches.get(i)[1];
      boolean keep = false;
      for (int[] range : protectedRanges) if (range[0] <= start && start < range[1]) { keep = true; break; }
      if (keep || FILENAME.matcher(text.substring(end)).find()) continue;
      String token = text.substring(start, end);
      if (token.startsWith("a") && !(BEFORE_COMMA.matcher(text.substring(0, start)).find()
          && AFTER_COMMA.matcher(text.substring(end)).find())) continue;
      int left = start;
      while (left > 0 && (text.charAt(left-1) == ' ' || text.charAt(left-1) == '\t')) left--;
      boolean comma = left > 0 && text.charAt(left-1) == ',';
      if (comma) start = left - 1;
      Matcher trailing = TRAILING.matcher(text.substring(end));
      if (trailing.find()) end += trailing.end();
      String prefix = text.substring(0, start);
      boolean sentence = prefix.isBlank() || SENTENCE_END.matcher(prefix).find();
      if (sentence && end < text.length() && text.charAt(end) == '.') {
        end++;
        while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) end++;
      }
      String suffix = text.substring(end);
      if (sentence && Character.isUpperCase(token.charAt(0))) {
        Matcher word = LETTERS.matcher(suffix);
        if (word.find() && word.group().equals(word.group().toLowerCase(Locale.ROOT))) {
          int first = Character.charCount(suffix.codePointAt(0));
          suffix = suffix.substring(0, first).toUpperCase(Locale.ROOT) + suffix.substring(first);
        }
      }
      if (comma && !suffix.isEmpty() && !Character.isWhitespace(suffix.charAt(0))
          && ".,;:!?".indexOf(suffix.charAt(0)) < 0) prefix += " ";
      else if (!suffix.isEmpty() && ".,;:!?".indexOf(suffix.charAt(0)) >= 0)
        prefix = prefix.replaceFirst("[ \\t]+$", "");
      text = prefix + suffix;
    }
    return text.isBlank() ? original : text;
  }
}
