package com.murdawkmedia.humtype.core;

import java.util.*;

/** Strict JSON subset for dictionaries and arrays of string maps. No SDK dependency. */
final class StringPairsJson {
  private final String input;
  private int pos;

  StringPairsJson(String input) {
    this.input = input;
  }

  List<Map<String, String>> array() {
    require('[');
    List<Map<String, String>> result = new ArrayList<>();
    if (!take(']')) {
      do {
        result.add(object());
      } while (take(','));
      require(']');
    }
    finish();
    return result;
  }

  /** Either the Linux file, with its two named maps, or one flat map of replacements. */
  void dictionary(Map<String, String> replacements, Map<String, String> snippets) {
    boolean file = false, flat = false;
    Set<String> seen = new HashSet<>();
    require('{');
    if (!take('}')) {
      do {
        String key = string();
        require(':');
        if (!seen.add(key))
          throw invalid();
        space();
        if (pos < input.length() && input.charAt(pos) == '"') {
          flat = true;
          replacements.put(key, string());
        } else {
          file = true;
          switch (key) {
            case "replacements" -> replacements.putAll(object());
            case "snippets" -> snippets.putAll(object());
            case "words" -> strings(); // Spelling hints. No rule uses them.
            case "version" -> require('1');
            default -> throw invalid();
          }
        }
      } while (take(','));
      require('}');
    }
    finish();
    if (file && flat)
      throw invalid();
  }
  private void strings() {
    require('[');
    if (take(']'))
      return;
    do {
      string();
    } while (take(','));
    require(']');
  }

  private Map<String, String> object() {
    require('{');
    Map<String, String> result = new LinkedHashMap<>();
    if (!take('}')) {
      do {
        String key = string();
        require(':');
        if (result.put(key, string()) != null)
          throw invalid();
      } while (take(','));
      require('}');
    }
    return result;
  }

  private void space() {
    while (pos < input.length() && " \t\r\n".indexOf(input.charAt(pos)) >= 0) pos++;
  }
  private void finish() {
    space();
    if (pos != input.length())
      throw invalid();
  }
  private boolean take(char c) {
    space();
    if (pos == input.length() || input.charAt(pos) != c)
      return false;
    pos++;
    return true;
  }
  private void require(char c) {
    if (!take(c))
      throw invalid();
  }
  private IllegalArgumentException invalid() {
    return new IllegalArgumentException("Invalid JSON at character " + (pos + 1));
  }

  private String string() {
    require('"');
    StringBuilder value = new StringBuilder();
    while (pos < input.length()) {
      char c = input.charAt(pos++);
      if (c == '"') {
        if (value.codePoints().anyMatch(cp -> cp >= 0xd800 && cp <= 0xdfff))
          throw invalid();
        return value.toString();
      }
      if (c < 32)
        throw invalid();
      if (c == '\\') {
        if (pos == input.length())
          throw invalid();
        c = input.charAt(pos++);
        if (c == 'u') {
          int code = 0;
          for (int i = 0; i < 4; i++) {
            if (pos == input.length())
              throw invalid();
            int digit = Character.digit(input.charAt(pos++), 16);
            if (digit < 0)
              throw invalid();
            code = code * 16 + digit;
          }
          c = (char) code;
        } else {
          int index = "\"\\/bfnrt".indexOf(c);
          if (index < 0)
            throw invalid();
          c = "\"\\/\b\f\n\r\t".charAt(index);
        }
      }
      value.append(c);
    }
    throw invalid();
  }

  static String write(Map<String, String> map) {
    StringJoiner object = new StringJoiner(",", "{", "}");
    map.forEach((key, value) -> object.add(quote(key) + ":" + quote(value)));
    return object.toString();
  }
  static String quote(String s) {
    StringBuilder result = new StringBuilder("\"");
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < 32)
        result.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
      else {
        if (c == '"' || c == '\\')
          result.append('\\');
        result.append(c);
      }
    }
    return result.append('"').toString();
  }
}
