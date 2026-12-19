package com.murphy.localvoice.core;

import static com.murphy.localvoice.core.TextPostProcessor.*;

import java.time.*;
import java.util.*;
import java.util.regex.*;

final class ProseFormatter {
  private ProseFormatter() {}
  static final List<String> SMALL = List.of(
      "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen"
          .split(" "));
  static final List<String> TENS =
      List.of("twenty thirty forty fifty sixty seventy eighty ninety".split(" "));
  static final List<String> MONTHS = List.of(
      "january february march april may june july august september october november december".split(
          " "));
  private static final List<String> DAYS = new ArrayList<>(List.of(
      "first second third fourth fifth sixth seventh eighth ninth tenth eleventh twelfth thirteenth fourteenth fifteenth sixteenth seventeenth eighteenth nineteenth twentieth"
          .split(" ")));
  static {
    for (int i = 0; i < 9; i++) DAYS.add("twenty " + DAYS.get(i));
    DAYS.add("thirtieth");
    DAYS.add("thirty first");
  }
  private static final String UNIT = "(?:dollars|bucks|percent)\\b";
  private static final String NUM = "(?:" + String.join("|", SMALL) + "|" + String.join("|", TENS)
      + "|hundred|thousand|million|billion|point|oh|[0-9]+)\\b";
  // Consume the entire run even if the scale is unsupported. Never format a suffix alone.
  private static final String RUN = NUM + "(?:[ \\t-]+" + NUM + ")*+";
  private static final Pattern NUMBER =
      regex("(?<![" + HesitationCleanup.WORD_CHARS + "./@\\\\$+'’-])(?:(" + String.join("|", MONTHS)
          + ")[ \\t]+(" + String.join("|", DAYS).replace(" ", "[ \\t-]+")
          + ")[ \\t]+((?:two[ \\t]+thousand[ \\t]+and[ \\t]+)?" + RUN + ")|(" + RUN + ")(?:[ \\t]+("
          + UNIT + "))?)");
  private static final Pattern UNCERTAIN = regex(
      "\\b(?:minus|negative|plus|between|dot|" + NUM + "[ \\t]+(?:and|or|to|through))[ \\t]+\\z");
  private static final Pattern SUFFIX = regex("[" + HesitationCleanup.WORD_CHARS + "/@\\\\'’%-]|\\."
      + HesitationCleanup.WORD + "|[ \\t]+(?:dot\\b|" + UNIT + ")");
  private static final Pattern LIST = regex(
      "(?m)(^|(?<=[.!?:])[ \\t]+|(?<=[.!?][ \\t]))((?:number[ \\t]+one|one|first)\\b[^.!?:\\n]+)([.!?](?=[ \\t]|$)|$)([ \\t]*)");
  private static final Pattern MARKER = regex("\\b(?:" + String.join("|", SMALL.subList(1, 20))
      + "|" + String.join("|", DAYS.subList(0, 19)) + ")\\b(?![ \\t]+" + UNIT + ")");
  private static final Pattern NUMBERED =
      regex("\\bnumber[ \\t]+(" + String.join("|", SMALL.subList(1, 20)) + ")\\b");
  private static final Pattern ITEM = regex(",?[ \\t]+([^,;]+)");
  private static final Pattern META_WORD = regex(META);

  private static int underHundred(List<String> words) {
    if (words.isEmpty())
      return 0;
    int tens = TENS.indexOf(words.get(0));
    if (words.size() == 1)
      return tens >= 0 ? (tens + 2) * 10 : SMALL.indexOf(words.get(0));
    int ones = SMALL.indexOf(words.get(1));
    return words.size() == 2 && tens >= 0 && ones >= 1 && ones <= 9 ? (tens + 2) * 10 + ones : -1;
  }

  private static String date(Matcher m) {
    String month = lower(m.group(1));
    int day = DAYS.indexOf(lower(m.group(2)).replaceAll("[ \\t-]+", " ")) + 1;
    List<String> words = List.of(lower(m.group(3)).split("[ \\t-]+"));
    int year;
    if (m.group(3).matches("[1-9][0-9]{3}"))
      year = Integer.parseInt(m.group(3));
    else if (words.size() >= 2 && words.get(0).equals("two") && words.get(1).equals("thousand")) {
      int rest = underHundred(
          words.subList(words.size() > 2 && words.get(2).equals("and") ? 3 : 2, words.size()));
      if (rest < 0)
        return null;
      year = 2000 + rest;
    } else {
      int rest = underHundred(words.subList(1, words.size()));
      if (rest < 10 || !(words.get(0).equals("nineteen") || words.get(0).equals("twenty")))
        return null;
      year = (words.get(0).equals("nineteen") ? 1900 : 2000) + rest;
    }
    try {
      LocalDate.of(year, MONTHS.indexOf(month) + 1, day);
    } catch (DateTimeException invalid) {
      return null;
    }
    return month.substring(0, 1).toUpperCase(Locale.ROOT) + month.substring(1) + " " + day + ", "
        + year;
  }

  private static String number(String text, Matcher m) {
    String before = text.substring(Math.max(0, m.start() - 80), m.start());
    if (META_BEFORE.matcher(before).find() || UNCERTAIN.matcher(before).find()
        || META_AFTER.matcher(text).region(m.end(), text.length()).lookingAt()
        || SUFFIX.matcher(text).region(m.end(), text.length()).lookingAt())
      return null;
    if (m.group(1) != null)
      return date(m);
    String raw = m.group(4), unit = m.group(5);
    List<String> words = List.of(lower(raw).split("[ \\t-]+"));
    if (words.size() > 15)
      return null;
    String value;
    if (SMALL.subList(0, 10).containsAll(words)) {
      if (raw.contains("-") || (unit == null && words.size() < 7))
        return null;
      StringBuilder digits = new StringBuilder();
      for (String word : words) digits.append(SMALL.indexOf(word));
      value = digits.toString();
    } else if (unit == null)
      return null;
    else if (raw.matches("[0-9]+"))
      value = raw;
    else {
      boolean hundreds = words.size() >= 2 && SMALL.subList(1, 10).contains(words.get(0))
          && words.get(1).equals("hundred");
      int amount = underHundred(hundreds ? words.subList(2, words.size()) : words);
      if (amount < 0)
        return null;
      value = Integer.toString(amount + (hundreds ? SMALL.indexOf(words.get(0)) * 100 : 0));
    }
    if (unit == null)
      return value;
    return unit.equalsIgnoreCase("percent") ? value + "%" : "$" + value;
  }

  static List<Span> markers(String body) {
    List<Span> markers = new ArrayList<>();
    boolean numbered = lower(body).startsWith("number");
    Matcher m = (numbered ? NUMBERED : MARKER).matcher(body);
    boolean ordinal = lower(body).startsWith("first");
    while (m.find()) {
      int i = markers.size();
      if (i >= 19 || (i == 0 && m.start() != 0)
          || !m.group(numbered ? 1 : 0).equalsIgnoreCase(ordinal ? DAYS.get(i) : SMALL.get(i + 1)))
        return List.of();
      markers.add(new Span(m.start(), m.end()));
    }
    return markers.size() < 3 ? List.of() : markers;
  }

  private static String bullets(Matcher m) {
    String body = m.group(2);
    List<Span> markers = markers(body);
    if (markers.isEmpty() || META_WORD.matcher(body).find())
      return null;
    List<String> items = new ArrayList<>();
    for (int i = 0; i < markers.size(); i++) {
      boolean last = i + 1 == markers.size();
      String raw =
          body.substring(markers.get(i).end(), last ? body.length() : markers.get(i + 1).start());
      if (!last)
        raw = raw.replaceFirst("(?i)[,;]?(?:[ \\t]+and)?[ \\t]+\\z", "");
      Matcher item = ITEM.matcher(raw);
      if (!item.matches() || item.group(1).isBlank() || item.group(1).split("\\s+").length > 8
          || lower(item.group(1)).matches("(?:hundred|thousand|million|billion)\\b.*"))
        return null;
      items.add(item.group(1));
    }
    if (lower(body).startsWith("one")) {
      Set<String> seen = new HashSet<>();
      boolean quantities = true;
      for (String item : items) {
        if (!seen.add(lower(item).replaceFirst("s\\z", "")))
          return null;
        quantities &= item.matches("\\p{L}+") && (lower(item).endsWith("s") == (seen.size() > 1));
      }
      if (quantities)
        return null;
    }
    boolean numbered = lower(body).startsWith("number");
    StringJoiner list = new StringJoiner("\n");
    for (int i = 0; i < items.size(); i++)
      list.add((numbered ? (i + 1) + ". " : "- ") + items.get(i));
    return (m.group(1).isEmpty() ? "" : "\n") + list + m.group(3)
        + (m.group(4).isEmpty() ? "" : "\n");
  }

  static Document format(Document doc) {
    for (Pattern pattern : List.of(LIST, NUMBER)) {
      List<Span> literals = doc.literals();
      List<Edit> edits = new ArrayList<>();
      int index = 0;
      Matcher m = pattern.matcher(doc.value());
      while (m.find()) {
        while (index < literals.size() && literals.get(index).end() <= m.start()) index++;
        if (index < literals.size() && literals.get(index).start() < m.end())
          continue;
        String value = pattern == LIST ? bullets(m) : number(doc.value(), m);
        if (value != null)
          edits.add(new Edit(m.start(), m.end(), value));
      }
      doc = doc.edit(edits);
    }
    return doc;
  }
}
