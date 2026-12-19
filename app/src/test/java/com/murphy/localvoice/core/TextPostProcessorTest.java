package com.murphy.localvoice.core;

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
    return TextPostProcessor.process(
        text, new TextPostProcessor.Options(level, undo, lines, dictionary));
  }
  public static void main(String[] args) throws Exception {
    String json = Files.readString(Path.of("app/src/test/resources/personalization-corpus.json"));
    List<Map<String, String>> corpus = new StringPairsJson(json).array();
    if (corpus.isEmpty())
      throw new AssertionError("Empty corpus");
    for (Map<String, String> c : corpus) {
      PersonalDictionary dictionary =
          PersonalDictionary.fromJson(c.getOrDefault("dictionary", "[]"));
      String input = c.get("input");
      check(c.get("expected"),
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
    check("$1 \\ \"é\"", d.apply("bye"), "literal escapes");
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
    String fingerprint = DestinationGuard.fingerprint("");
    DestinationGuard.Snapshot multiline = new DestinationGuard.Snapshot(
        "editor", 1, "message", 2, fingerprint, 0, 0, false, false, true, true);
    DestinationGuard.Snapshot single = new DestinationGuard.Snapshot(
        "editor", 1, "message", 2, fingerprint, 0, 0, false, false, true, false);
    DestinationGuard guard = new DestinationGuard();
    long generation = guard.bind(multiline);
    check(true, guard.target().multiLine, "bound multiline");
    check(false, guard.observe(single), "changed IME flags");
    check(true, guard.claimCommit(generation, multiline) == null, "latched IME change");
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
    try {
      new PersonalDictionary(Map.of("a", "x".repeat(10000))).apply("a ".repeat(30));
      throw new AssertionError("unbounded expansion");
    } catch (IllegalArgumentException expected) {
      checks++;
    }
    if (failed != 0)
      throw new AssertionError(failed + " failed of " + checks);
    System.out.println(
        "TextPostProcessorTest: PASS (" + checks + " checks, " + corpus.size() + " corpus cases)");
  }
}
