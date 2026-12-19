package com.murphy.localvoice.core;

import static com.murphy.localvoice.core.TextPostProcessor.*;

import java.util.*;
import java.util.regex.*;

/** Only consider a bounded local part and a domain with a plausible final label. */
final class SpokenEmail {
  private SpokenEmail() {}
  private static final String LABEL = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
  private static final String DOT = "(?:\\.(?=[a-z0-9])|[ \\t]+\\.[ \\t]+|[ \\t,;:]+dot[ \\t,;:]+)";
  private static final Pattern DOMAIN = regex(LABEL + "(?:" + DOT + LABEL + ")+(?!["
      + HesitationCleanup.WORD_CHARS + "/@\\\\-]|\\.[" + HesitationCleanup.WORD_CHARS + "-])");
  private static final Pattern AT = regex("\\bat(?:[ \\t,;:]+(?:sign|symbol))?\\b|@");
  private static final Pattern GAP = regex("(?:[ \\t,;:]|\\.(?=[ \\t]))*");
  private static final Pattern BREAK = regex("\\b(?:"
      + "new line|next line|line break|new paragraph|start a new paragraph".replace(" ", "[ \\t]+")
      + ")\\b[ \\t]*");
  private static final Pattern LEAD = regex(
      "\\b(?:e-?mail(?:[ \\t]+address)?(?:[ \\t]+is)?|address[ \\t]+is|send(?:[ \\t]+(?:it|this|that))?[ \\t]+to|reply[ \\t]+to|contact|tell|write|message|use|say|type)[ \\t:]+");
  private static final Pattern LOCATION =
      regex("\\b(?:look|meet|visit|work|located|available|learn|read|see|find)\\b[^.!?\\n]*\\z");
  private static final Set<String> STOP = Set.of((
      "at look meet meeting us me you them it this that here there online available located visit website site found more details see read work working arrive arriving stay staying back home is are was were be i we they and to my email address please the can will with from hello thanks information")
          .split(" "));
  private static final String ATOM = "[a-z0-9!#$%&'*+/=?^_\u0060{|}~-]++";
  private static final String SYMBOL =
      "[ \\t,;:]+(dot|period|underscore|under[ \\t]+score|dash|hyphen|plus)(?:[ \\t]+(?:sign|symbol))?[ \\t,;:]+";
  private static final Pattern LOCAL = regex(ATOM + "(?:\\." + ATOM + ")*");
  private static final Pattern TAIL = regex("(?<![" + HesitationCleanup.WORD_CHARS + "./@+%\\\\-])"
      + ATOM + "(?:(?:" + SYMBOL + "|[ \\t]*\\.[ \\t]*|[ \\t]+[_+-][ \\t]+)" + ATOM + "){0,16}\\z");
  private static final Pattern SYMBOLS = regex(SYMBOL);
  private static final Pattern SEPARATOR = regex(DOT);

  static String domainBeforePeriod(String text, int start, String gap) {
    if (gap.isBlank() && start > 0) {
      String last = text.substring(Math.max(0, start - 512), start);
      if (last.matches("(?s).*(?:@|https?://)\\S+"))
        return gap;
    }
    if (start > 0 && text.charAt(start - 1) != '\n')
      return null;
    String domain = gap.replaceFirst("[ \\t.,!?:;]+\\z", "");
    if (domain.length() > 512 || !DOMAIN.matcher(domain).matches())
      return null;
    if (lower(domain).matches(".*\\bdot[ \\t,;:]+[a-z]{2,63}"))
      return lower(SEPARATOR.matcher(domain).replaceAll("."));
    return lower(domain).matches(".*\\.[a-z]{2,63}") ? domain : null;
  }

  private static String local(String raw, boolean words) {
    Matcher m = SYMBOLS.matcher(raw);
    StringBuffer out = new StringBuffer();
    while (m.find()) {
      String symbol = switch (lower(m.group(1))) {
        case "dot", "period" -> ".";
        case "dash", "hyphen" -> "-";
        case "plus" -> "+";
        default -> "_";
      };
      m.appendReplacement(out, symbol);
    }
    String value = m.appendTail(out).toString().replaceAll("[ \\t]*([._+-])[ \\t]*", "$1");
    String[] tokens = value.split("\\s+");
    if (tokens.length > (words ? 4 : 1))
      return null;
    for (String token : tokens)
      if (STOP.contains(lower(token)))
        return null;
    value = String.join("", tokens);
    return value.length() <= 64 && LOCAL.matcher(value).matches() ? value : null;
  }

  private record Mailbox(int start, String value) {}
  private static Mailbox before(String text, int end) {
    int base = Math.max(0, end - 512);
    String left = text.substring(base, end).replaceFirst("[ \\t,;:.]+\\z", "");
    int start = left.lastIndexOf('\n') + 1;
    Matcher boundary = BREAK.matcher(left).region(start, left.length());
    while (boundary.find()) start = boundary.end();
    Matcher sentence =
        Pattern.compile("(?<![ \\t])[.!?][ \\t]+").matcher(left).region(start, left.length());
    while (sentence.find()) start = sentence.end();
    left = left.substring(start);
    base += start;
    int lead = 0;
    Matcher leads = LEAD.matcher(left);
    while (leads.find()) lead = leads.end();
    String raw = left.substring(lead);
    String value = local(raw, true);
    if (value != null && !AT.matcher(raw).find())
      return new Mailbox(base + lead, value);
    if (lead == 0 && LOCATION.matcher(left).find())
      return null;
    Matcher tail = TAIL.matcher(left);
    if (!tail.find())
      return null;
    value = local(tail.group(), false);
    return value == null ? null : new Mailbox(base + tail.start(), value);
  }

  static Document format(Document doc, PersonalDictionary dictionary) {
    String text = doc.value();
    Matcher at = AT.matcher(text);
    List<Edit> edits = new ArrayList<>();
    int cursor = 0;
    while (at.find()) {
      if (at.start() < cursor)
        continue;
      Matcher gap = GAP.matcher(text).region(at.end(), text.length());
      gap.lookingAt();
      int right = gap.end(), limit = Math.min(text.length(), right + 512);
      Matcher boundary = BREAK.matcher(text).region(right, limit);
      if (boundary.find())
        limit = boundary.start();
      Matcher domain = DOMAIN.matcher(text).region(right, limit);
      if (!domain.lookingAt())
        continue;
      String normalized = lower(SEPARATOR.matcher(domain.group()).replaceAll("."));
      if (normalized.length() > 253 || !normalized.matches("(?:" + LABEL + "\\.)+[a-z]{2,63}"))
        continue;
      Mailbox box = before(text, at.start());
      if (box == null || box.start < cursor
          || (box.start > 0
              && text.substring(box.start - 1, box.start)
                  .matches("[" + HesitationCleanup.WORD_CHARS + "./@+%\\\\-]")))
        continue;
      Matcher literal = HesitationCleanup.LITERALS.matcher(text);
      boolean protectedText = false;
      while (literal.find() && literal.start() < domain.end())
        if (literal.end() > box.start)
          protectedText = true;
      if (protectedText)
        continue;
      // A corrected name may supply the complete local part verbatim.
      // Do not run an expansion back through the dictionary.
      int start = box.start;
      String address = box.value + "@" + normalized;
      boolean expanded = false;
      for (Span span : doc.spans()) {
        if (span.end() <= box.start || span.start() >= domain.end())
          continue;
        if (span.start() == box.start && span.end() == box.start + box.value.length()
            && text.startsWith(box.value, box.start)) {
          start = span.end();
          address = "@" + normalized;
          expanded = true;
        } else {
          protectedText = true;
          break;
        }
      }
      if (protectedText)
        continue;
      edits.add(
          new Edit(start, domain.end(), expanded ? address : dictionary.apply(address), true));
      cursor = domain.end();
    }
    return doc.edit(edits);
  }
}
