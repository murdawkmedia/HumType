package com.murdawkmedia.humtype.core;

import java.util.*;

/** Stored replacements and snippets. The shared text rules match and apply them. */
public final class PersonalDictionary {
  public static final PersonalDictionary EMPTY = new PersonalDictionary(Map.of());
  private final Map<String, String> pairs, snippets;

  public PersonalDictionary(Map<String, String> entries) {
    this(entries, Map.of());
  }
  public PersonalDictionary(Map<String, String> entries, Map<String, String> snippets) {
    pairs = checked(entries);
    this.snippets = checked(snippets);
  }
  private static Map<String, String> checked(Map<String, String> entries) {
    entries.forEach((spoken, written) -> {
      if (spoken.isBlank() || written == null)
        throw new IllegalArgumentException("Missing spoken phrase");
    });
    return Collections.unmodifiableMap(new LinkedHashMap<>(entries));
  }

  public Map<String, String> entries() {
    return pairs;
  }
  /** Each one must be the whole dictation. */
  public Map<String, String> snippets() {
    return snippets;
  }

  /** This dictionary added to another. Its own entry wins when both have the phrase. */
  public PersonalDictionary over(PersonalDictionary other) {
    Set<String> own = new HashSet<>();
    for (Map<String, String> map : List.of(pairs, snippets))
      map.keySet().forEach(key -> own.add(key.strip().toLowerCase(Locale.ROOT)));
    return new PersonalDictionary(
        merge(own, pairs, other.pairs), merge(own, snippets, other.snippets));
  }
  private static Map<String, String> merge(
      Set<String> own, Map<String, String> first, Map<String, String> second) {
    Map<String, String> result = new LinkedHashMap<>(first);
    second.forEach((key, value) -> {
      if (!own.contains(key.strip().toLowerCase(Locale.ROOT)))
        result.put(key, value);
    });
    return result;
  }

  public String toJson() {
    return "{\"replacements\":" + StringPairsJson.write(pairs)
        + ",\"snippets\":" + StringPairsJson.write(snippets) + "}";
  }

  /** Reads the Linux dictionary file, a flat map, or an array of pairs. */
  public static PersonalDictionary fromJson(String json) {
    StringPairsJson reader = new StringPairsJson(json);
    if (json.stripLeading().startsWith("{")) {
      Map<String, String> pairs = new LinkedHashMap<>(), snippets = new LinkedHashMap<>();
      reader.dictionary(pairs, snippets);
      return new PersonalDictionary(pairs, snippets);
    }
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
