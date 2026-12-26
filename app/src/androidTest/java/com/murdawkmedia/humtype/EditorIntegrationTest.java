package com.murdawkmedia.humtype;
import android.content.Intent;
import android.test.InstrumentationTestCase;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import com.murdawkmedia.humtype.core.CleanupLevel;
import com.murdawkmedia.humtype.core.PersonalDictionary;
import com.murdawkmedia.humtype.core.TextPostProcessor;
import com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService;
import com.murdawkmedia.humtype.core.DestinationGuard;
/** Generated text only. Requires accessibility explicitly enabled in isolated emulator. */
public final class EditorIntegrationTest extends InstrumentationTestCase {
  private FixtureActivity fixture;
  private DestinationGuard.Snapshot eligibleInitial() throws Exception {
    final DestinationGuard.Snapshot[] current = {null};
    getInstrumentation().runOnMainSync(() -> fixture.editor.setSelection(2));
    Thread.sleep(300);
    getInstrumentation().runOnMainSync(() -> fixture.editor.setSelection(7));
    Thread.sleep(400);
    getInstrumentation().runOnMainSync(
        () -> current[0] = VoiceAccessibilityService.currentSnapshot());
    assertTrue(
        "Test must begin with an eligible destination", DestinationGuard.eligible(current[0]));
    return current[0];
  }
  @Override
  protected void setUp() throws Exception {
    super.setUp();
    fixture = (FixtureActivity) getInstrumentation().startActivitySync(
        new Intent(getInstrumentation().getTargetContext(), FixtureActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    Thread.sleep(1800);
  }

  @Override
  protected void tearDown() throws Exception {
    getInstrumentation().runOnMainSync(() -> fixture.finish());
    super.tearDown();
  }
  public void testSharedDictionaryKeepsLastGoodCopy() throws Exception {
    android.content.Context c = getInstrumentation().getTargetContext();
    String link = "https://dictionary.invalid/a.json";
    PersonalDictionary before = VoiceController.dictionary(c);
    try {
      SharedDictionary.setLink(c, link, "secret");
      SharedDictionary.finish(c, link,
          "{\"version\":1,\"replacements\":{\"ack me\":\"Acme\",\"bo\":\"Beau\"},\"snippets\":{},\"words\":[]}", null);
      VoiceController.setDictionary(c, new PersonalDictionary(java.util.Map.of("Bo", "Bo")));
      assertEquals("Bo met Acme.", VoiceController.clean(c, "Bo met ack me.").text());
      SharedDictionary.finish(c, link, null, "HTTP 500");
      assertEquals("Acme", SharedDictionary.load(c).entries().get("ack me"));
      assertTrue(SharedDictionary.status(c).contains("HTTP 500"));
      SharedDictionary.finish(c, "https://old.invalid/", "{\"x\":\"y\"}", null);
      assertEquals("Acme", SharedDictionary.load(c).entries().get("ack me"));
      SharedDictionary.setLink(c, "", "");
      SharedDictionary.finish(c, link, "{\"x\":\"y\"}", null);
      assertTrue(SharedDictionary.load(c).entries().isEmpty());
    } finally {
      SharedDictionary.setLink(c, "", "");
      VoiceController.setDictionary(c, before);
    }
  }
  public void testInsertsAtCursorWithoutSend() throws Exception {
    assertTrue("Accessibility must be enabled in isolated emulator",
        VoiceAccessibilityService.connected());
    final boolean[] requested = {false};
    getInstrumentation().runOnMainSync(() -> {
      DestinationGuard.Snapshot s = VoiceAccessibilityService.currentSnapshot();
      assertNotNull("Focused editor required", s);
      long g = VoiceController.arm(s);
      requested[0] = VoiceAccessibilityService.deliver(g, "spoken ");
      if (!requested[0])
        requested[0] = VoiceAccessibilityService.insertExplicit("spoken ");
    });
    Thread.sleep(500);
    assertTrue(requested[0]);
    assertEquals("before spoken after", fixture.editor.getText().toString());
    assertEquals(0, fixture.sends);
  }
  public void testSpokenParagraphInMultilineEditor() throws Exception {
    DestinationGuard.Snapshot initial = eligibleInitial();
    assertTrue(initial.multiLine);
    String text = TextPostProcessor.process("Meet Tuesday, actually, Wednesday new paragraph pay five bucks",
        new TextPostProcessor.Options(
            CleanupLevel.LIGHT, true, false, initial.multiLine, PersonalDictionary.EMPTY)).text();
    assertEquals("Meet Wednesday\n\npay $5", text);
    getInstrumentation().runOnMainSync(() -> assertTrue(VoiceAccessibilityService.insertExplicit(text)));
    Thread.sleep(500);
    assertEquals("before Meet Wednesday\n\npay $5after", fixture.editor.getText().toString());
    assertEquals(0, fixture.sends);
  }

  /** The same cases as on Linux, through the bridge that ships. */
  public void testSharedTextRulesOnAndroid() throws Exception {
    String json;
    try (java.io.InputStream in = getInstrumentation().getContext().getAssets().open("personalization-corpus.json")) {
      json = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
    org.json.JSONArray corpus = new org.json.JSONArray(json);
    assertEquals(700, corpus.length());
    long start = android.os.SystemClock.elapsedRealtime();
    for (int i = 0; i < corpus.length(); i++) {
      org.json.JSONObject item = corpus.getJSONObject(i);
      TextPostProcessor.Result result = TextPostProcessor.process(item.getString("input"),
          new TextPostProcessor.Options(CleanupLevel.LIGHT, !"off".equals(item.optString("backtrack")),
              true, true, PersonalDictionary.fromJson(item.optString("dictionary", "[]"))));
      assertTrue("Shared library must run", result.cleaned());
      assertEquals(item.optString("whole_sentences", item.getString("expected")), result.text());
      if (i == 0) android.util.Log.i("LocalVoiceFixture", "firstRuleMs=" + (android.os.SystemClock.elapsedRealtime() - start));
    }
    android.util.Log.i("LocalVoiceFixture", "corpusMs=" + (android.os.SystemClock.elapsedRealtime() - start));
  }

  public void testExplicitOriginalCannotSubmitSendEditor() throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      fixture.editor.setImeOptions(EditorInfo.IME_ACTION_SEND);
      fixture.getSystemService(InputMethodManager.class).restartInput(fixture.editor);
    });
    Thread.sleep(500);
    assertFalse(eligibleInitial().multiLine);
    getInstrumentation().runOnMainSync(() ->
        assertTrue(VoiceAccessibilityService.insertExplicit("one\r\n\ntwo ")));
    Thread.sleep(500);
    assertEquals("before one two after", fixture.editor.getText().toString());
    assertEquals(0, fixture.sends);
  }

  public void testProtectedFieldsBlockExplicitInsertion() throws Exception {
    assertProtected(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
    assertProtected(InputType.TYPE_CLASS_NUMBER, 0);
    assertProtected(InputType.TYPE_CLASS_PHONE, 0);
    assertProtected(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
  }
  private void assertProtected(int type, int options) throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      fixture.editor.setRawInputType(type);
      fixture.editor.setImeOptions(options);
      fixture.getSystemService(InputMethodManager.class).restartInput(fixture.editor);
    });
    Thread.sleep(500);
    getInstrumentation().runOnMainSync(() -> {
      DestinationGuard.Snapshot target = VoiceAccessibilityService.currentSnapshot();
      assertTrue(target == null || target.protectedField);
      assertFalse(VoiceAccessibilityService.insertExplicit("wrong"));
    });
    assertEquals("before after", fixture.editor.getText().toString());
  }

  // Fields as real apps present them. Speech always takes a moment, so each test waits
  // between tapping the mic and the words arriving, as a dictation does.
  private interface Change { void run() throws Exception; }
  private long armHere() {
    final long[] generation = {-1};
    getInstrumentation().runOnMainSync(() -> {
      DestinationGuard.Snapshot s = VoiceAccessibilityService.currentSnapshot();
      if (s != null) generation[0] = VoiceController.arm(s);
    });
    assertTrue("The floating button needs a focused field", generation[0] >= 0);
    return generation[0];
  }
  private void dictate(String words, Change whileSpeaking) throws Exception {
    long generation = armHere();
    whileSpeaking.run();
    Thread.sleep(600);
    final boolean[] requested = {false};
    getInstrumentation().runOnMainSync(() ->
        requested[0] = VoiceAccessibilityService.deliver(generation, words));
    assertTrue("Words must go in without another tap", requested[0]);
    Thread.sleep(600);
  }
  private android.widget.EditText show(android.widget.EditText field) throws Exception {
    getInstrumentation().runOnMainSync(() -> focus(field));
    Thread.sleep(1500);
    return field;
  }
  private void focus(android.view.View field) {
    fixture.setContentView(field);
    field.requestFocus();
    fixture.getSystemService(InputMethodManager.class).showSoftInput(field, 0);
  }
  private android.widget.EditText field(String hint) {
    final android.widget.EditText[] made = {null};
    getInstrumentation().runOnMainSync(() -> {
      made[0] = new android.widget.EditText(fixture);
      made[0].setHint(hint);
    });
    return made[0];
  }
  public void testEmptyMessageBoxTakesTheWords() throws Exception {
    android.widget.EditText box = show(field("Message"));
    dictate("Hello there.", () -> {});
    assertEquals("Hello there.", box.getText().toString());
  }
  /** Many apps report no text and no cursor for a field, above all when it is empty. */
  private android.widget.EditText silentField() throws Exception {
    android.widget.EditText box = field(null);
    getInstrumentation().runOnMainSync(() -> box.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
      @Override public void onInitializeAccessibilityNodeInfo(android.view.View host, android.view.accessibility.AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(host, info);
        info.setText(null);
        info.setTextSelection(-1, -1);
      }
    }));
    return show(box);
  }
  public void testFieldThatHidesItsTextTakesTheWords() throws Exception {
    android.widget.EditText box = silentField();
    dictate("Hello there.", () -> {});
    assertEquals("Hello there.", box.getText().toString());
  }
  public void testInsertButtonWorksInFieldThatHidesItsText() throws Exception {
    android.widget.EditText box = silentField();
    final boolean[] requested = {false};
    getInstrumentation().runOnMainSync(() ->
        requested[0] = VoiceAccessibilityService.insertExplicit("Hello there."));
    assertTrue("The Insert button must work", requested[0]);
    Thread.sleep(600);
    assertEquals("Hello there.", box.getText().toString());
  }
  /** The two ways a keyboard holds a word: typing a new one, and reopening one already there. */
  public void testHalfTypedWordIsKept() throws Exception {
    android.widget.EditText box = show(field("Message"));
    dictate("and more", () -> getInstrumentation().runOnMainSync(() ->
        box.onCreateInputConnection(new EditorInfo()).setComposingText("typed", 1)));
    assertEquals("typed and more", box.getText().toString());
  }
  public void testReopenedWordIsKept() throws Exception {
    android.widget.EditText box = show(field("Message"));
    dictate("and more", () -> getInstrumentation().runOnMainSync(() -> {
      box.setText("typed");
      box.setSelection(5);
      box.onCreateInputConnection(new EditorInfo()).setComposingRegion(0, 5);
    }));
    assertEquals("typed and more", box.getText().toString());
  }
  public void testTypingWhileSpeakingStillInserts() throws Exception {
    eligibleInitial();
    dictate("spoken ", () ->
        getInstrumentation().runOnMainSync(() -> fixture.editor.append(" changed")));
    assertEquals("before spoken after changed", fixture.editor.getText().toString());
    assertEquals(0, fixture.sends);
  }
  public void testAppRestartingItsInputStillInserts() throws Exception {
    android.widget.EditText box = show(field("Message"));
    dictate("Hello there.", () -> getInstrumentation().runOnMainSync(() ->
        fixture.getSystemService(InputMethodManager.class).restartInput(box)));
    assertEquals("Hello there.", box.getText().toString());
  }
  public void testSecondDictationGetsASpace() throws Exception {
    android.widget.EditText box = show(field("Message"));
    dictate("First one.", () -> {});
    dictate("Second one.", () -> {});
    assertEquals("First one. Second one.", box.getText().toString());
  }
  /** The Insert button in the app: the words land in the next text field, once. */
  public void testInsertFromTheAppFillsTheNextField() throws Exception {
    android.content.Context c = getInstrumentation().getTargetContext();
    VoiceController.saveResult(c, "Hello there.");
    try {
      getInstrumentation().runOnMainSync(() -> {
        VoiceController.guard.cancel();
        fixture.setContentView(new android.view.View(fixture));
      });
      Thread.sleep(600);
      getInstrumentation().runOnMainSync(() -> VoiceAccessibilityService.insertInNextField(false));
      Thread.sleep(600);
      android.widget.EditText box = show(field("Message"));
      assertEquals("Hello there.", box.getText().toString());
      Thread.sleep(600);
      assertEquals("Hello there.", box.getText().toString());
      assertTrue(VoiceController.message(), VoiceController.message().startsWith("Inserted"));
    } finally {
      VoiceController.result(c).delete();
    }
  }
  /** The same engine as Chrome and most web-based apps. */
  private void webField(String html) throws Exception {
    android.webkit.WebView[] web = {openPage(html)};
    dictate("Hello there.", () -> {});
    java.util.concurrent.SynchronousQueue<String> text = new java.util.concurrent.SynchronousQueue<>();
    getInstrumentation().runOnMainSync(() -> web[0].evaluateJavascript("e.value||e.innerText",
        value -> new Thread(() -> { try { text.put(value); } catch (InterruptedException ignored) { } }).start()));
    assertEquals("\"Hello there.\"", text.poll(5, java.util.concurrent.TimeUnit.SECONDS));
  }
  private android.webkit.WebView openPage(String html) throws Exception {
    final android.webkit.WebView[] web = {null};
    getInstrumentation().runOnMainSync(() -> {
      web[0] = new android.webkit.WebView(fixture);
      web[0].getSettings().setJavaScriptEnabled(true);
      web[0].loadDataWithBaseURL("https://fixture.invalid/", "<body>" + html, "text/html", "utf-8", null);
      focus(web[0]);
    });
    Thread.sleep(4000);
    int[] at = new int[2];
    getInstrumentation().runOnMainSync(() -> web[0].getLocationOnScreen(at));
    getInstrumentation().getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        .executeShellCommand("input tap " + (at[0] + 300) + " " + (at[1] + 300)).close();
    Thread.sleep(3000);
    return web[0];
  }
  public void testWebPasswordIsRefused() throws Exception {
    openPage("<input id=e type=password style='width:90%;height:200px'>");
    getInstrumentation().runOnMainSync(() -> {
      DestinationGuard.Snapshot s = VoiceAccessibilityService.currentSnapshot();
      assertTrue(s == null || s.protectedField);
      assertFalse(VoiceAccessibilityService.insertExplicit("wrong"));
    });
  }
  public void testWebTextBoxTakesTheWords() throws Exception {
    webField("<textarea id=e placeholder=Message style='width:90%;height:200px'></textarea>");
  }
  public void testWebRichTextTakesTheWords() throws Exception {
    webField("<div id=e contenteditable style='height:200px'></div>");
  }
  public void testFocusChangePreventsWrongField() throws Exception {
    DestinationGuard.Snapshot initial = eligibleInitial();
    final long[] generation = {0};
    getInstrumentation().runOnMainSync(() -> {
      generation[0] = VoiceController.arm(initial);
      fixture.other.requestFocus();
    });
    Thread.sleep(400);
    getInstrumentation().runOnMainSync(
        () -> assertFalse(VoiceAccessibilityService.deliver(generation[0], "wrong")));
    assertEquals("other", fixture.other.getText().toString());
  }
  public void testCancelRejectsLateCommit() throws Exception {
    DestinationGuard.Snapshot initial = eligibleInitial();
    getInstrumentation().runOnMainSync(() -> {
      long g = VoiceController.arm(initial);
      VoiceController.guard.cancel();
      assertFalse(VoiceAccessibilityService.deliver(g, "late"));
    });
    assertEquals("before after", fixture.editor.getText().toString());
  }
}
