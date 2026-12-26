package com.murdawkmedia.humtype.core;

import java.nio.file.*;
import java.util.*;

public final class TextPostProcessorTest {
  private static int checks, failed;
  private static void check(Object expected, Object actual, String name) {
    checks++;
    if (!expected.equals(actual)) {
      failed++;
      System.err.println(name + " expected [" + expected + "] got [" + actual + "]");
    }
  }
  private static String process(
      String text, CleanupLevel level, boolean undo, boolean lines, PersonalDictionary dictionary) {
    TextPostProcessor.Result result = TextPostProcessor.process(
        text, new TextPostProcessor.Options(level, undo, true, lines, dictionary));
    check(true, result.cleaned(), "rules ran: " + text);
    return result.text();
  }
  private static String apply(String text, PersonalDictionary dictionary) {
    TextPostProcessor.Result result = TextPostProcessor.dictionaryOnly(
        text, new TextPostProcessor.Options(CleanupLevel.LIGHT, true, true, true, dictionary));
    return result.cleaned() ? result.text() : null;
  }
  private static void sharedDictionary() throws Exception {
    String file = "{\n  \"version\": 1,\n  \"replacements\": {\"ack me\": \"Acme\", \"bo\": \"Beau\"},"
        + " \"snippets\": {\"sign off\": \"Thanks,\\nSam\"}, \"words\": [\"Zoë\", \"n8n\"]}\n";
    PersonalDictionary shared = PersonalDictionary.fromJson(file);
    check(Map.of("ack me", "Acme", "bo", "Beau"), shared.entries(), "file replacements");
    check("Call Acme.", apply("Call ack me.", shared), "shared replacement");
    check("Thanks,\nSam", process("Sign off.", CleanupLevel.LIGHT, true, true, shared), "shared snippet");
    check(shared.snippets(), PersonalDictionary.fromJson(shared.toJson()).snippets(), "snippet round trip");
    PersonalDictionary both = new PersonalDictionary(Map.of("Bo", "Bo", "Sign Off", "Bye")).over(shared);
    check(Map.of("Bo", "Bo", "Sign Off", "Bye", "ack me", "Acme"), both.entries(), "phone entry wins");
    check(Map.of(), both.snippets(), "phone entry hides a shared snippet");
    check(file, DictionaryDownload.check(file.getBytes("UTF-8")), "download accepted");
    for (byte[] bad : List.of("<html>".getBytes(), new byte[0], new byte[] {'{', (byte) 0xff},
             "{\"replacements\":[]}".getBytes(), "{\"version\":2}".getBytes(),
             "{\"a\":\"b\",\"snippets\":{}}".getBytes(), (file + " ".repeat(256 * 1024)).getBytes("UTF-8"))) {
      try {
        DictionaryDownload.check(bad);
        throw new AssertionError("bad download accepted");
      } catch (java.io.IOException expected) {
        checks++;
      }
    }
    for (String bad : List.of("", "http://a.example/x", "https:///x", "https://u:p@a.example/x", "a b", "file:///x"))
      check(false, DictionaryDownload.isValid(bad), "link " + bad);
    check(true, DictionaryDownload.isValid("https://a.example:10000/x/dictionary.json"), "link");
  }
  public static void main(String[] args) throws Exception {
    // Otherwise the fallback to the original text could hide a missing library.
    check(true, NativeText.LOADED, "library loaded");
    String json = Files.readString(Path.of("app/src/test/resources/personalization-corpus.json"));
    List<Map<String, String>> corpus = new StringPairsJson(json).array();
    if (corpus.isEmpty())
      throw new AssertionError("Empty corpus");
    for (Map<String, String> c : corpus) {
      PersonalDictionary dictionary =
          PersonalDictionary.fromJson(c.getOrDefault("dictionary", "[]"));
      String input = c.get("input");
      check(c.getOrDefault("whole_sentences", c.get("expected")),
          process(input, CleanupLevel.LIGHT, !"off".equals(c.get("backtrack")), true, dictionary),
          input);
    }
    check(CleanupLevel.LIGHT, CleanupLevel.fromPreferences(null, true), "legacy default");
    check(CleanupLevel.NONE, CleanupLevel.fromPreferences(null, false), "opt out");
    check(CleanupLevel.NONE, CleanupLevel.fromPreferences("none", true), "off overrides legacy");
    check(
        CleanupLevel.LIGHT, CleanupLevel.fromPreferences("light", false), "light overrides legacy");
    PersonalDictionary d = PersonalDictionary.fromJson(
        "[{\"from\":\"hello\",\"to\":\"Hi\\n\\nthere\"},{\"spoken\":\"bye\",\"written\":\"$1 \\\\ \\\"\\u00e9\\\"\"}]");
    check("$1 \\ \"é\"", apply("bye", d), "literal escapes");
    check(d.entries(), PersonalDictionary.fromJson(d.toJson()).entries(), "round trip");
    for (String bad : List.of("[{}]", "[{\"from\":\"x\",\"to\":42}]", "{}[]", "[", "{\"\":\"bad\"}",
             "{\"a\":\"b\",}")) {
      try {
        PersonalDictionary.fromJson(bad);
        throw new AssertionError("bad import accepted");
      } catch (IllegalArgumentException expected) {
        checks++;
      }
    }
    sharedDictionary();
    check("Hi there ok next",
        process("hello new line ok new paragraph next", CleanupLevel.NONE, false, false, d),
        "safe dictionary");
    check("A B C D E", TextPostProcessor.forDestination("A\r\nB\n\nC\u2028D\u0085E", false),
        "safe original");
    check("- pack - walk - drive",
        process("one pack two walk three drive", CleanupLevel.LIGHT, true, false, d), "safe list");
    check("Um, Hi\n\nthere, twenty dollars.",
        process("Um, hello comma twenty dollars period", CleanupLevel.NONE, false, true, d), "off");
    check("Meet Wednesday",
        process("Meet Tuesday ACTUALLY, Wednesday", CleanupLevel.NONE, true, true, d),
        "independent correction");
    DestinationGuard.Snapshot multiline = new DestinationGuard.Snapshot(
        "editor", 1, "message", 2, false, true);
    DestinationGuard.Snapshot single = new DestinationGuard.Snapshot(
        "editor", 1, "message", 2, false, false);
    DestinationGuard guard = new DestinationGuard();
    long generation = guard.bind(multiline);
    check(true, guard.target().multiLine, "bound multiline");
    check(true, guard.claimCommit(generation, single), "changed IME flags still insert");
    for (String text : new String[] {"Done.", "word", "5", "(ok)"})
      check(true, TextPostProcessor.needsSpaceAt(text, text.length()), "space after " + text);
    for (String text : new String[] {"", "a ", "a\n", "(", "“", "https://", "me@"})
      check(false, TextPostProcessor.needsSpaceAt(text, text.length()), "no space after " + text);
    check(false, TextPostProcessor.needsSpaceAt("word", 0), "start");
    check(false, TextPostProcessor.needsSpaceAt("word", -1), "unknown cursor");
    check(false, TextPostProcessor.needsSpaceAt(null, 3), "hidden text");
    check(" Next", TextPostProcessor.withLeadingSpace("Next"), "adds one space");
    check(" and", TextPostProcessor.withLeadingSpace(" and"), "never doubles it");
    check(", and", TextPostProcessor.withLeadingSpace(", and"), "not before punctuation");
    check("Done. um, ten dollars",
        process("Done period alias", CleanupLevel.LIGHT, true, true,
            new PersonalDictionary(Map.of("alias", "um, ten dollars"))),
        "literal after shortening");
    check("Mail custom",
        process("Mail alex at example dot com", CleanupLevel.LIGHT, true, true,
            new PersonalDictionary(Map.of("alex at example dot com", "custom"))),
        "dictionary priority");
    check("1. pack\n2. walk\n3. drive",
        process("number one pack number two walk number three drive", CleanupLevel.LIGHT, true,
            true, d),
        "numbered list");
    check("Keep ſemicolon.",
        process("Keep ſemicolon period", CleanupLevel.LIGHT, true, true, d),
        "non-ASCII command lookalike");
    String malformed = "a+".repeat(220) + "?\" at example.org";
    check(malformed, process(malformed, CleanupLevel.LIGHT, true, true, d), "malformed mailbox");
    String run = "one ".repeat(3000) + "two@host";
    check(run, process(run, CleanupLevel.LIGHT, true, true, d), "long number run");
    check("Please send it. ER stays.",
        process("Please, erm, send it. ER stays.", CleanupLevel.LIGHT, true, true, d),
        "paired erm");
    check("Meet Wednesday\n\npay $5",
        process("Meet Tuesday, actually, Wednesday new paragraph pay five bucks",
            CleanupLevel.LIGHT, true, true, d),
        "multiline correction");
    check("A $10.\n- pack\n- walk\n- rest",
        process("A ten bucks period new line one pack two walk three rest", CleanupLevel.LIGHT,
            true, true, d),
        "multiple formats");
    TextPostProcessor.Options automatic =
        new TextPostProcessor.Options(
            CleanupLevel.LIGHT, true, false, false, PersonalDictionary.EMPTY);
    check("The trial period ends Friday. Bye.",
        TextPostProcessor.process("The trial period ends Friday. New line. Bye.", automatic).text(),
        "punctuation words are speech by default");
    check("Let's meet Wednesday.",
        TextPostProcessor.process("Let's meet Tuesday. Scratch that. Let's meet Wednesday.", automatic)
            .text(), "correction as a sentence");
    check(new TextPostProcessor.Result("", true),
        TextPostProcessor.process("Book the red car, um, scratch that.", automatic), "withdrawn");
    String huge = "a ".repeat(30) + "\nb";
    check(new TextPostProcessor.Result(huge.replace('\n', ' '), false),
        TextPostProcessor.process(huge, new TextPostProcessor.Options(CleanupLevel.LIGHT, true, false,
            false, new PersonalDictionary(Map.of("a", "x".repeat(10000))))), "unbounded expansion");
    String[][] hesitations = {
      {"Um, please send uh the file.", "Please send the file."},
      {"Hello, um, world.", "Hello, world."},
      {"Ah, that makes sense.", "Ah, that makes sense."},
      {"UM and UH acronyms", "UM and UH acronyms"},
      {"I guess, like, you know, this works.", "I guess, like, you know, this works."},
      {"\"um, uh\" is quoted.", "\"um, uh\" is quoted."},
      {"`um` and ```uh``` are code.", "`um` and ```uh``` are code."},
      {"https://um.example/uh um@example.org", "https://um.example/uh um@example.org"},
      {"um.txt and uh.example", "um.txt and uh.example"},
      {"um-like /um and éum umé", "um-like /um and éum umé"},
      {"First. Um, second.\n\nUh, third.", "First. Second.\n\nThird."},
      {"Hello, uh.", "Hello."},
      {"No fillers.\n\nSame formatting.", "No fillers.\n\nSame formatting."},
      {"Party 🎉, um, 你好.", "Party 🎉, 你好."}
    };
    for (String[] pair : hesitations) {
      check(pair[1], process(pair[0], CleanupLevel.LIGHT, true, true, PersonalDictionary.EMPTY), pair[0]);
      check(pair[0], process(pair[0], CleanupLevel.NONE, true, true, PersonalDictionary.EMPTY), "off: " + pair[0]);
    }
    if (failed != 0)
      throw new AssertionError(failed + " failed of " + checks);
    System.out.println(
        "TextPostProcessorTest: PASS (" + checks + " checks, " + corpus.size() + " corpus cases)");
  }
}
