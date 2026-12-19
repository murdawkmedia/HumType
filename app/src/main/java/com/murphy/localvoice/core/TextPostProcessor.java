package com.murphy.localvoice.core;

import java.util.*;
import java.util.regex.*;

/** Deterministic English dictation. All offsets refer to UTF-16 in the current pass. */
public final class TextPostProcessor {
  private TextPostProcessor() {}
  // Same upper bound as the result store. Check before allocating large expansions.
  public static final int RESULT_LIMIT = 256000;
  public record Options(CleanupLevel level, boolean backtrackEnabled, boolean allowNewlines,
      PersonalDictionary dictionary) {}

  public static String process(String raw, Options options) {
    boolean light = options.level == CleanupLevel.LIGHT;
    Document doc = options.dictionary.replace(raw.strip());
    // Addresses own their spoken symbols, including "period" and "dash".
    if (light)
      doc = SpokenEmail.format(doc, options.dictionary);
    doc = commands(doc);
    if (light)
      doc = ProseFormatter.format(doc);
    if (options.backtrackEnabled && Backtrack.CUE.matcher(doc.value).find()) {
      Document revised = Backtrack.apply(doc);
      // Removing a cue can complete a list or expose an amount.
      doc = light && revised != doc ? ProseFormatter.format(revised) : revised;
    }
    String result = light ? HesitationCleanup.clean(doc.value, doc.spans, true) : doc.value;
    return forDestination(result, options.allowNewlines);
  }

  private static final Pattern BREAK_RUN =
      Pattern.compile("[\\r\\n\\u000b\\f\\u0085\\u2028\\u2029]+");
  public static String forDestination(String text, boolean allowNewlines) {
    return allowNewlines ? text : BREAK_RUN.matcher(text).replaceAll(" ");
  }

  record Span(int start, int end) {}
  record Edit(int start, int end, String value, boolean literal) {
    Edit(int start, int end, String value) {
      this(start, end, value, false);
    }
  }
  record Document(String value, List<Span> spans) {
    /** Carry dictionary spans through non-overlapping edits, never reparse their contents. */
    Document edit(List<Edit> edits) {
      if (edits.isEmpty())
        return this;
      List<Span> next = new ArrayList<>();
      StringBuilder out = new StringBuilder();
      int cursor = 0, index = 0;
      for (Edit edit : edits) {
        if (edit.start < cursor)
          continue;
        while (index < spans.size() && spans.get(index).end <= edit.start) {
          Span span = spans.get(index++);
          int delta = out.length() - cursor;
          next.add(new Span(span.start + delta, span.end + delta));
        }
        if (index < spans.size() && spans.get(index).start < edit.end)
          continue;
        if ((long) out.length() + edit.start - cursor + edit.value.length() > RESULT_LIMIT)
          throw new IllegalArgumentException("Result too large");
        out.append(value, cursor, edit.start);
        if (edit.literal)
          next.add(new Span(out.length(), out.length() + edit.value.length()));
        out.append(edit.value);
        cursor = edit.end;
      }
      int delta = out.length() - cursor;
      while (index < spans.size()) {
        Span span = spans.get(index++);
        next.add(new Span(span.start + delta, span.end + delta));
      }
      return new Document(out.append(value, cursor, value.length()).toString(), next);
    }

    List<Span> literals() {
      List<Span> ranges = new ArrayList<>(spans);
      Matcher m = HesitationCleanup.LITERALS.matcher(value);
      while (m.find()) ranges.add(new Span(m.start(), m.end()));
      ranges.sort(Comparator.comparingInt(Span::start));
      return ranges;
    }
  }

  static Pattern regex(String pattern) {
    return Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  }
  static String lower(String text) {
    return text.toLowerCase(Locale.ROOT);
  }
  static final String LEFT = "(?<![" + HesitationCleanup.WORD_CHARS + "./@\\\\'’-])";
  static final String RIGHT =
      "(?![" + HesitationCleanup.WORD_CHARS + "/@\\\\'’-]|\\." + HesitationCleanup.WORD + ")";
  static final String META =
      "\\b(?:remove|delete|say|type|spell|quote|the[ \\t]+(?:word|symbol))\\b";
  static final Pattern META_BEFORE =
      regex(META + "(?:[ \\t]+" + HesitationCleanup.WORD + "+)?[ \\t]+\\z");
  static final Pattern META_AFTER =
      regex("[ \\t]+(?:" + HesitationCleanup.WORD + "+[ \\t]+)?" + META);

  private static final Map<String, String> COMMANDS =
      Map.ofEntries(Map.entry("period", "."), Map.entry("full stop", "."), Map.entry("comma", ","),
          Map.entry("question mark", "?"), Map.entry("exclamation point", "!"),
          Map.entry("exclamation mark", "!"), Map.entry("colon", ":"), Map.entry("semicolon", ";"),
          Map.entry("ellipsis", "…"), Map.entry("hyphen", "-"), Map.entry("dash", "-"),
          Map.entry("open quote", "\""), Map.entry("close quote", "\""),
          Map.entry("open parenthesis", "("), Map.entry("close parenthesis", ")"),
          Map.entry("open bracket", "["), Map.entry("close bracket", "]"),
          Map.entry("new line", "\n"), Map.entry("next line", "\n"), Map.entry("line break", "\n"),
          Map.entry("new paragraph", "\n\n"), Map.entry("start a new paragraph", "\n\n"));
  private static final Pattern COMMAND = regex(
      LEFT + "(?:" + String.join("|", COMMANDS.keySet()).replace(" ", "[ \\t]+") + ")" + RIGHT);
  private static final Pattern MARKS = Pattern.compile("[ \\t]*[.,!?:;]+");
  private record Token(int start, int end, String name) {}

  private static Document commands(Document doc) {
    String text = doc.value;
    Matcher matcher = COMMAND.matcher(text);
    if (!matcher.find())
      return doc;
    List<Token> tokens = new ArrayList<>();
    int cursor = 0, lastClose = -1;
    List<Span> ranges = doc.literals();
    ranges.add(new Span(text.length(), text.length()));
    for (Span span : ranges) {
      if (span.end < cursor)
        continue;
      matcher.region(cursor, Math.max(cursor, span.start));
      while (matcher.find()) {
        String name = lower(matcher.group()).replaceAll("[ \\t]+", " ");
        // Unicode case-insensitive matching may also find a non-ASCII lookalike.
        if (!COMMANDS.containsKey(name))
          continue;
        if (name.equals("close quote"))
          lastClose = tokens.size();
        tokens.add(new Token(matcher.start(), matcher.end(), name));
      }
      tokens.add(new Token(Math.max(cursor, span.start), span.end, null));
      cursor = span.end;
    }
    List<Edit> edits = new ArrayList<>();
    cursor = 0;
    boolean join = false, quoted = false, converted = false;
    for (int i = 0; i < tokens.size(); i++) {
      Token token = tokens.get(i);
      String name = token.name;
      String gap = text.substring(cursor, token.start);
      if (join)
        gap = gap.replaceFirst("^[ \\t]+", "");
      join = false;
      if (!quoted)
        gap = gap.replaceAll("[ \\t]+", " ")
                  .replaceAll(" (?=[.,!?:;])", "")
                  .replaceAll("([!?])(?=" + HesitationCleanup.WORD + ")", "$1 ");
      if (name == null || (quoted && !name.equals("close quote"))) {
        if (!gap.equals(text.substring(cursor, token.start)))
          edits.add(new Edit(cursor, token.start, gap));
        cursor = token.end;
        continue;
      }
      int limit = tokens.get(i + 1).start;
      boolean opening = name.startsWith("open ");
      String domain =
          name.equals("period") ? SpokenEmail.domainBeforePeriod(text, cursor, gap) : null;
      if (domain != null)
        gap = domain;
      else if (!quoted
          && (META_BEFORE.matcher(gap).find()
              || (!(name.equals("open quote") && i < lastClose)
                  && META_AFTER.matcher(text).region(token.end, limit).lookingAt()))) {
        edits.add(new Edit(cursor, token.start, gap));
        cursor = token.end;
        continue;
      }
      converted = true;
      String symbol = COMMANDS.get(name);
      if (!opening)
        gap = gap.replaceFirst("[ \\t]+\\z", "");
      boolean mark = ".,!?:;…".contains(symbol);
      if (mark)
        gap = gap.replaceFirst("[.,!?:;]+\\z", "").replaceFirst("[ \\t]+\\z", "");
      int end = token.end;
      if (mark || symbol.startsWith("\n")) {
        Matcher auto = MARKS.matcher(text).region(end, limit);
        if (auto.lookingAt()) {
          end = auto.end();
          if (mark && end < limit && Character.isLetterOrDigit(text.codePointAt(end)))
            symbol += " ";
        }
      }
      if (name.endsWith(" quote"))
        quoted = opening;
      join = opening || symbol.equals("-") || symbol.startsWith("\n");
      edits.add(new Edit(cursor, end, gap + symbol));
      cursor = end;
    }
    return converted ? doc.edit(edits) : doc;
  }
}
