package com.murphy.localvoice.core;

import java.util.*;
import java.util.regex.*;

/** Whole-token, longest-first, single-pass substitutions. Written values are literal. */
public final class PersonalDictionary {
  public static final PersonalDictionary EMPTY = new PersonalDictionary(Map.of());
  private final Map<String, String> pairs;
  private final Pattern pattern;
  private final Map<String, String> lookup = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

  public PersonalDictionary(Map<String, String> entries) {
    pairs = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    List<String> keys = new ArrayList<>(pairs.keySet());
    keys.sort(Comparator.comparingInt(String::length)
            .reversed()
            .thenComparing(String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Comparator.naturalOrder()));
    StringJoiner alternatives = new StringJoiner("|");
    for (String key : keys) {
      if (key.isBlank() || pairs.get(key) == null)
        throw new IllegalArgumentException("Missing spoken phrase");
      if (lookup.putIfAbsent(key, pairs.get(key)) == null)
        alternatives.add(Pattern.quote(key));
    }
    String word = HesitationCleanup.WORD;
    pattern = keys.isEmpty()
        ? null
        : Pattern.compile("(?<!" + word + ")(?:" + alternatives + ")(?!" + word + ")",
              Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  }

  public Map<String, String> entries() {
    return pairs;
  }
  public String apply(String text) {
    return replace(text).value();
  }

  TextPostProcessor.Document replace(String text) {
    TextPostProcessor.Document source = new TextPostProcessor.Document(text, List.of());
    if (pattern == null)
      return source;
    List<TextPostProcessor.Edit> edits = new ArrayList<>();
    Matcher m = pattern.matcher(text);
    while (m.find()) {
      String written = lookup.get(m.group());
      if (written != null)
        edits.add(new TextPostProcessor.Edit(m.start(), m.end(), written, true));
    }
    return source.edit(edits);
  }

  public String toJson() {
    StringJoiner array = new StringJoiner(",", "[", "]");
    pairs.forEach((key, value)
                      -> array.add("{\"spoken\":" + StringPairsJson.quote(key)
                          + ",\"written\":" + StringPairsJson.quote(value) + "}"));
    return array.toString();
  }

  public static PersonalDictionary fromJson(String json) {
    StringPairsJson reader = new StringPairsJson(json);
    if (json.stripLeading().startsWith("{"))
      return new PersonalDictionary(reader.map());
    Map<String, String> pairs = new LinkedHashMap<>();
    for (Map<String, String> pair : reader.array()) {
      boolean spoken = pair.containsKey("spoken");
      String key = pair.get(spoken ? "spoken" : "from");
      String value = pair.get(spoken ? "written" : "to");
      if (pair.size() != 2 || key == null || value == null || pairs.put(key, value) != null)
        throw new IllegalArgumentException("Expected unique spoken and written pairs");
    }
    return new PersonalDictionary(pairs);
  }
}
