package com.murphy.localvoice.core;

import static com.murphy.localvoice.core.ProseFormatter.*;
import static com.murphy.localvoice.core.TextPostProcessor.*;

import java.util.*;
import java.util.regex.*;

/** Corrections stay in a single unprotected clause. Weak cues need a changed argument. */
final class Backtrack {
  private Backtrack() {}
  static final Pattern CUE = regex(LEFT
      + "(?:(actually|i[ \\t]+mean)|(?:scratch|forget|cancel|strike)[ \\t]+that|never[ \\t]+mind|no[ \\t]+wait|wait[ \\t]+no)"
      + RIGHT);
  private static final Pattern MARK = Pattern.compile("[,;–—]|-(?=[ \\t])");
  private static final Pattern PAUSE = Pattern.compile("[ \\t]*(?:" + MARK + ")[ \\t]*");
  private static final Pattern WORD = Pattern.compile("[^\\s,;–—]+");
  private static final Pattern BREAK =
      Pattern.compile("(?m)^[ \\t]*(?:[-*•]|[0-9]+[.)])[ \\t]+|[!?…]+|\\.++(?!"
          + HesitationCleanup.WORD + ")|[\\r\\n]+");
  private static final Pattern ABBREV =
      regex("\\b(?:dr|mr|mrs|ms|prof|sr|jr|st|etc|e\\.g|i\\.e)\\.\\z");
  private static final Pattern LIST_START =
      regex("(?:^|:)[ \\t]*(?=(?:number[ \\t]+one|one|first)\\b)");
  private static final Pattern FRAGMENT = regex(
      "(?:[-–—…]|\\b(?:i|we|you|he|she|they|the|a|an|to|and|or|um+|uh+|am|is|are|was|were|would|should|could|will|can))[, \\t]*\\z");
  private static final Pattern INTERJECTION = regex(
      "(?:(?:um+|uh+m*|ah+|hm+|er+m*|huh|like|you[ \\t]+know(?:[ \\t]+what)?|sorry|oh|okay|ok|well|so|right|alright|anyway|yeah|yes|no|nah|wait|hold[ \\t]+on|look|listen|thanks|i[ \\t]+guess|i[ \\t]+think|i[ \\t]+mean)(?:[ \\t]++|\\z))++");
  private static final Set<String> SUBJECTS = Set.of("he i it she they we you".split(" "));
  private static final Set<String> REPORTING = Set.of(
      "according answer answered ask asked goes like message messaged remind reminded reminding reminds replied reply respond said say saying says tell telling tells text texted told went words write wrote yell yelled"
          .split(" "));
  private static final Set<String> GOVERNORS = Set.of(
      "also are be can cannot could decided did do does gonna gotta had has have he i is it just keeps lets may might must never not please pls shall she should still they to wanna was we were will would you"
          .split(" "));
  private static final Set<String> SUBORDINATORS = Set.of(
      "after although as assuming because before even given if in now once provided since so though unless until when whenever where wherever whether while"
          .split(" "));
  private static final Set<String> STOPWORDS = Set.of(
      "a actually after all also although am an and another any anybody anyone anything are as assuming at be because been before being both but by can cannot could decided did do does each eight eighteen eighty either eleven even every everybody everyone everything few fifteen fifty five for forty four fourteen from given gonna gotta had has have he her here hers herself him himself his how i if in is it its itself just keeps lets little many may me might mine more most much must my myself neither never nine nineteen ninety no nobody not nothing now of on once one or other our ours ourselves please pls provided seven seventeen seventy several shall she should since six sixteen sixty so some somebody someone something still ten than thanks that the their theirs them themselves then there these they thirteen thirty this those though three to twelve twenty two unless until us wanna was we were what when whenever where wherever whether which while who whom whose why will with would yes you your yours yourself yourselves zero"
          .split(" "));
  private static final Set<String> ACTIONS =
      Set.of("book call email go meet pay schedule send start wait write".split(" "));
  private static final Set<String> NAMES = Set.of(
      "Alex Alice Bob Chris Jamie Jane Jo Jones Kim Maria Pat Paul Sam Sarah Smith".split(" "));
  private static final Set<String> WEEKDAYS =
      Set.of("friday monday saturday sunday thursday tuesday wednesday".split(" "));
  private static final Set<String> HOURS = Set.of(
      "0 1 10 11 12 13 14 15 16 17 18 19 2 20 21 22 23 3 4 5 6 7 8 9 eight eleven five four nine one seven six ten three twelve two zero"
          .split(" "));
  private static final Pattern CLOCK =
      regex("(?:" + String.join("|", HOURS) + "|[0-9]{1,2}:[0-9]{2})");
  private static final Pattern AM = regex("\\b" + CLOCK + "[ \\t]+am\\z");

  private enum Kind { LITERAL, ITEM, STOP, BREAK, END }
  private record Boundary(int start, int end, Kind kind) {}

  private static List<Boundary> boundaries(Document doc) {
    StringBuilder layout = new StringBuilder(doc.value());
    List<Boundary> bounds = new ArrayList<>();
    for (Span s : doc.literals()) {
      for (int i = s.start(); i < s.end(); i++) layout.setCharAt(i, 'x');
      bounds.add(new Boundary(s.start(), s.end(), Kind.LITERAL));
    }
    Matcher stops = BREAK.matcher(layout);
    int cursor = 0;
    while (true) {
      boolean found = stops.find();
      int start = found ? stops.start() : layout.length();
      if (found && stops.group().equals(".")
          && ABBREV.matcher(layout).region(Math.max(0, start - 10), stops.end()).find())
        continue;
      Matcher lead = LIST_START.matcher(layout).region(cursor, start);
      if (lead.find()) {
        String body = layout.substring(lead.end(), start);
        for (Span item : markers(body))
          bounds.add(new Boundary(lead.end() + item.start(), lead.end() + item.end(), Kind.ITEM));
      }
      if (!found)
        break;
      Kind kind = ".!?…".indexOf(stops.group().charAt(0)) >= 0 ? Kind.STOP : Kind.BREAK;
      bounds.add(new Boundary(start, stops.end(), kind));
      cursor = stops.end();
    }
    bounds.sort(Comparator.comparingInt(Boundary::start));
    bounds.add(new Boundary(layout.length(), layout.length(), Kind.END));
    return bounds;
  }

  private static boolean governs(List<String> words) {
    String first = lower(words.get(0)),
           last = lower(words.get(words.size() - 1)).replace('’', '\'');
    String prev = words.size() < 2 ? "" : lower(words.get(words.size() - 2));
    return GOVERNORS.contains(last) || last.matches(".*(?:ly|n't|'ll|'d|'ve|'re|'s|'m)")
        || (last.equals("am") && !CLOCK.matcher(prev).matches())
        || (last.equals("us") && prev.equals("let"))
        || (SUBORDINATORS.contains(first) && !first.equals("after"))
        || (first.equals("after") && words.size() > 2);
  }

  private enum Type { WEEKDAY, MONTH, NUMBER, TIME, RELATIVE, DIRECTION, NAME }
  private record Slot(int index, Type type) {}
  private static Slot slot(List<String> words) {
    int i = words.size() - 1;
    String raw = words.get(i), last = lower(raw), prev = i > 0 ? lower(words.get(i - 1)) : "";
    if ((last.equals("am") || last.equals("pm")) && CLOCK.matcher(prev).matches())
      return new Slot(i - 1, Type.TIME);
    if (TENS.contains(prev) && SMALL.subList(1, 10).contains(last))
      return new Slot(i - 1, Type.NUMBER);
    if (WEEKDAYS.contains(last))
      return new Slot(i, Type.WEEKDAY);
    if (MONTHS.contains(last))
      return new Slot(i, Type.MONTH);
    if (SMALL.contains(last) || TENS.contains(last) || last.matches("[0-9]+(?:\\.[0-9]+)?"))
      return new Slot(i, Type.NUMBER);
    if (last.matches("noon|midnight|[0-9]{1,2}:[0-9]{2}(?:am|pm)?|[0-9]{1,2}(?:am|pm)"))
      return new Slot(i, Type.TIME);
    if (last.matches("today|tomorrow|yesterday|later|tonight"))
      return new Slot(i, Type.RELATIVE);
    if (last.matches("north|south|east|west"))
      return new Slot(i, Type.DIRECTION);
    return NAMES.contains(raw) ? new Slot(i, Type.NAME) : null;
  }

  private static List<String> folded(List<String> words) {
    List<String> out = new ArrayList<>();
    for (String word : words) out.add(lower(word));
    return out;
  }
  private static int displaced(
      List<String> words, List<String> replacement, boolean weak, boolean pause) {
    Slot old = slot(words), next = slot(replacement);
    if (old == null || next == null)
      return -1;
    List<String> a = folded(words), b = folded(replacement);
    if (next.index == 1 && next.type == Type.RELATIVE && NAMES.contains(replacement.get(0))
        && b.get(1).matches("today|tomorrow|tonight"))
      next = new Slot(0, Type.NAME);
    if (weak
        && (next.type == Type.DIRECTION || next.type == Type.RELATIVE
            || (next.type == Type.NAME && pause)))
      return -1;
    if (a.subList(old.index, a.size()).equals(b.subList(next.index, b.size()))
        || (next.type == Type.NAME && a.get(old.index).equals(b.get(next.index))))
      return -1;
    if (next.index > 0) {
      int head = a.get(0).equals("please") && !b.get(0).equals("please") ? 1 : 0;
      if (old.index < head || old.type != next.type || (weak && pause))
        return -1;
      List<String> prefix = a.subList(head, old.index);
      if (!prefix.equals(b.subList(0, next.index)))
        return -1;
      int content = 0;
      for (String word : prefix)
        if (word.matches("\\p{L}+") && !STOPWORDS.contains(word) && !word.endsWith("ly"))
          content++;
      return content >= 2
              || (prefix.size() == 2 && ACTIONS.contains(prefix.get(0))
                  && prefix.get(1).equals("it"))
          ? head
          : -1;
    }
    return old.type == next.type || (old.type == Type.TIME && HOURS.contains(b.get(0)))
            || (next.type == Type.TIME && HOURS.contains(a.get(old.index)))
        ? old.index
        : -1;
  }

  private static boolean fresh(List<String> words) {
    return words.size() >= 2
        && (ACTIONS.contains(lower(words.get(0)))
            || (words.size() >= 3 && lower(words.get(0)).matches("this|that|it")
                && lower(words.get(1)).matches("is|was")));
  }

  private static Span phrase(String left) {
    List<Span> pauses = new ArrayList<>();
    Matcher m = MARK.matcher(left);
    while (m.find()) pauses.add(new Span(m.start(), m.end()));
    int end = left.length();
    for (int i = pauses.size() - 1; i >= 0; i--) {
      Span pause = pauses.get(i);
      if (!INTERJECTION.matcher(left.substring(pause.end(), end).strip()).matches())
        return new Span(pause.end(), end);
      end = pause.start();
    }
    return new Span(0, INTERJECTION.matcher(left.substring(0, end).strip()).matches() ? 0 : end);
  }

  private static boolean reported(String left, Span phrase) {
    String lead = left.substring(0, phrase.end()).stripTrailing();
    if (META_BEFORE.matcher(lead.substring(Math.max(0, lead.length() - 80)) + " ").find())
      return true;
    Matcher words = WORD.matcher(lead);
    while (words.find())
      if (REPORTING.contains(lower(words.group())))
        return true;
    for (String part : MARK.split(left.substring(0, phrase.start()))) {
      Matcher head = WORD.matcher(part);
      if (head.find() && SUBORDINATORS.contains(lower(head.group())))
        return true;
    }
    return false;
  }

  private record Revision(String text, int removed, boolean abandoned) {}
  private static Revision retract(String clause, String boundary, boolean sentence,
      boolean afterLiteral, boolean beforeLiteral) {
    Matcher cue = CUE.matcher(clause);
    int cursor = 0, removed = 0;
    boolean abandoned = false;
    StringBuilder out = new StringBuilder();
    while (cue.find()) {
      boolean weak = cue.group(1) != null;
      Matcher pause = PAUSE.matcher(clause).region(cue.end(), clause.length());
      int end = clause.length();
      if (pause.lookingAt())
        end = pause.end();
      else if (!clause.substring(cue.end()).isBlank() || !boundary.strip().matches("\\.?"))
        continue;
      if (end == clause.length() && (boundary.startsWith("?") || boundary.startsWith("!")))
        continue;
      Matcher next = MARK.matcher(clause).region(end, clause.length());
      boolean hasPause = next.find();
      String retry = clause.substring(end, hasPause ? next.start() : clause.length()).strip();
      List<String> replacement = retry.isEmpty() ? List.of() : List.of(retry.split("\\s+"));
      if (weak
          && (boundary.equals("...") || boundary.equals("…")
              || (FRAGMENT.matcher(clause).find() && !AM.matcher(clause).find())
              || replacement.isEmpty() || !Character.isLetterOrDigit(clause.codePointAt(end))
              || (beforeLiteral && !hasPause)))
        continue;
      String before = clause.substring(cursor, cue.start()).stripTrailing();
      if (before.isEmpty())
        continue;
      boolean paused = ",;–—-".indexOf(before.charAt(before.length() - 1)) >= 0;
      if (!paused && !weak)
        continue;
      String left = paused ? before.substring(0, before.length() - 1).stripTrailing() : before;
      Span phrase = phrase(left);
      if (reported(left, phrase) || CUE.matcher(left).region(phrase.start(), phrase.end()).find()
          || CUE.matcher(clause).region(end, clause.length()).lookingAt())
        continue;
      List<String> words = new ArrayList<>();
      List<Integer> starts = new ArrayList<>();
      Matcher word = WORD.matcher(left).region(phrase.start(), phrase.end());
      while (word.find()) {
        words.add(word.group());
        starts.add(cursor + word.start());
      }
      int n = words.size();
      if (n == 0 || words.get(n - 1).codePoints().noneMatch(Character::isLetterOrDigit)
          || (weak ? SUBJECTS.contains(lower(words.get(n - 1))) : governs(words)))
        continue;
      int base = Math.max(0, n - 8);
      int index = replacement.isEmpty()
          ? -1
          : displaced(words.subList(base, n), replacement, weak, hasPause);
      if (index < 0) {
        if (weak
            || (replacement.isEmpty()
                && (n > 8 || (phrase.start() == 0 && (afterLiteral || cursor > 0)))))
          continue;
        boolean whole = clause.substring(0, starts.get(base)).isBlank();
        if (!replacement.isEmpty() && n > 1 && whole && !fresh(replacement))
          continue;
        abandoned = replacement.isEmpty() && phrase.end() < left.length() && whole;
        index = 0;
      }
      removed += n - base - index;
      String prefix = clause.substring(cursor, starts.get(base + index));
      out.append(replacement.isEmpty() ? prefix.replaceFirst("[ \\t,;–—]+\\z", "") : prefix);
      cursor = end;
    }
    String revised = out.append(clause, cursor, clause.length()).toString();
    if (removed > 0 && sentence && Character.isUpperCase(clause.stripLeading().codePointAt(0))) {
      Matcher first = Pattern.compile("\\s*(\\p{L}+)").matcher(revised);
      if (first.lookingAt() && lower(first.group(1)).equals(first.group(1))) {
        int i = first.start(1), j = i + Character.charCount(revised.codePointAt(i));
        revised = revised.substring(0, i) + revised.substring(i, j).toUpperCase(Locale.ROOT)
            + revised.substring(j);
      }
    }
    return new Revision(revised, removed, abandoned);
  }

  static Document apply(Document doc) {
    String text = doc.value();
    int cursor = 0, removed = 0, pendingBreak = -1, marker = -1;
    boolean sentence = true, afterLiteral = false;
    List<Edit> edits = new ArrayList<>();
    for (Boundary b : boundaries(doc)) {
      if (b.start < cursor)
        continue;
      String clause = text.substring(cursor, b.start);
      Revision r = retract(
          clause, text.substring(b.start, b.end), sentence, afterLiteral, b.kind == Kind.LITERAL);
      removed += r.removed;
      boolean empty = r.removed > 0 && r.text.matches("[ \\t,;]*");
      if (empty && r.abandoned && cursor == 0 && b.end == text.length()
          && (b.kind == Kind.STOP || b.kind == Kind.END))
        return new Document("", List.of());
      if (empty && marker >= 0) {
        int start = marker;
        if (b.kind == Kind.STOP || b.kind == Kind.END)
          while (start > 0 && " \t,;".indexOf(text.charAt(start - 1)) >= 0) start--;
        edits.add(new Edit(start, b.start, ""));
      } else if (r.removed > 0) {
        int start = cursor;
        int end = empty && b.kind == Kind.STOP ? b.end : b.start;
        if (empty && b.end == text.length() && pendingBreak >= 0) {
          start = pendingBreak;
          while (!edits.isEmpty() && edits.get(edits.size() - 1).start() >= start)
            edits.remove(edits.size() - 1);
        }
        edits.add(new Edit(start, end, empty ? "" : r.text));
      }
      if (!r.text.isBlank() || (!empty && b.kind != Kind.BREAK))
        pendingBreak = -1;
      if (b.kind == Kind.BREAK && pendingBreak < 0)
        pendingBreak = b.start;
      marker = b.kind == Kind.ITEM ? b.start : -1;
      cursor = b.end;
      sentence = b.kind == Kind.STOP || b.kind == Kind.BREAK;
      afterLiteral = b.kind == Kind.LITERAL;
    }
    if (removed == 0)
      return doc;
    Document result = doc.edit(edits);
    int retained = 0;
    Matcher m = WORD.matcher(result.value());
    while (m.find())
      if (m.group().codePoints().anyMatch(Character::isLetterOrDigit)
          && !HesitationCleanup.FILLERS.matcher(m.group().replaceAll("^[.!?…]+|[.!?…]+\\z", ""))
              .matches())
        retained++;
    return removed > retained ? doc : result;
  }
}
