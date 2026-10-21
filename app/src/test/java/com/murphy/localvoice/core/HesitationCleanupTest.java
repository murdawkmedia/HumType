package com.murphy.localvoice.core;

/** Generated English fixtures only; keep literals and all non-filler wording. */
public final class HesitationCleanupTest {
  public static void main(String[] args) {
    String[][] cases = {
      {"Um, please send uh the file.", "Please send the file."},
      {"Hello, um, world.", "Hello world."},
      {"One, ah, two.", "One two."},
      {"Ah, that makes sense.", "Ah, that makes sense."},
      {"ah there", "ah there"}, {"UM and UH acronyms", "UM and UH acronyms"},
      {"ummm, well", "well"}, {"Uhh, hello.", "Hello."},
      {"I guess, like, you know, this works.", "I guess, like, you know, this works."},
      {"The ums and ahs remain literal.", "The ums and ahs remain literal."},
      {"\"um, uh\" is quoted.", "\"um, uh\" is quoted."},
      {"‘um’ and “uh” are quotes.", "‘um’ and “uh” are quotes."},
      {"`um` and ```uh``` are code.", "`um` and ```uh``` are code."},
      {"https://um.example/uh um@example.org", "https://um.example/uh um@example.org"},
      {"um.txt and uh.example", "um.txt and uh.example"},
      {"um-like /um and éum umé", "um-like /um and éum umé"},
      {"First. Um, second.\n\nUh, third.", "First. Second.\n\nThird."},
      {"Hello, uh.", "Hello."},
      {"Um. hello", "Hello"},
      {"Send um: details.", "Send: details."},
      {"No fillers.\n\nSame formatting.", "No fillers.\n\nSame formatting."},
      {"Um, uh.", "Um, uh."}
    };
    for (String[] pair : cases) {
      String actual = HesitationCleanup.process(pair[0], true);
      if (!pair[1].equals(actual)) throw new AssertionError("Generated cleanup mismatch: " + pair[0] + " -> " + actual);
      if (!pair[0].equals(HesitationCleanup.process(pair[0], false))) throw new AssertionError("Disabled cleanup changed words");
    }
    System.out.println("HesitationCleanupTest: PASS (" + cases.length*2 + " checks)");
  }
}
