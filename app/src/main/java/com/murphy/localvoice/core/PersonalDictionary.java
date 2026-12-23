package com.murphy.localvoice.core;

import java.util.*;

/** Stored replacements. The shared text rules match and apply them. */
public final class PersonalDictionary {
  public static final PersonalDictionary EMPTY = new PersonalDictionary(Map.of());
  private final Map<String, String> pairs;

  public PersonalDictionary(Map<String, String> entries) {
    pairs = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    pairs.forEach((spoken, written) -> {
      if (spoken.isBlank() || written == null)
        throw new IllegalArgumentException("Missing spoken phrase");
    });
  }

  public Map<String, String> entries() {
    return pairs;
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
