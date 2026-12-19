package com.murphy.localvoice;
import android.content.Intent;
import android.test.InstrumentationTestCase;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import com.murphy.localvoice.core.CleanupLevel;
import com.murphy.localvoice.core.PersonalDictionary;
import com.murphy.localvoice.core.TextPostProcessor;
import com.murphy.localvoice.accessibility.VoiceAccessibilityService;
import com.murphy.localvoice.core.DestinationGuard;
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
        new TextPostProcessor.Options(CleanupLevel.LIGHT, true, initial.multiLine, PersonalDictionary.EMPTY));
    assertEquals("Meet Wednesday\n\npay $5", text);
    getInstrumentation().runOnMainSync(() -> assertTrue(VoiceAccessibilityService.insertExplicit(text)));
    Thread.sleep(500);
    assertEquals("before Meet Wednesday\n\npay $5after", fixture.editor.getText().toString());
    assertEquals(0, fixture.sends);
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

  public void testProtectedFieldsBlockExplicitInsertionAndFingerprint() throws Exception {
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
      assertTrue(target == null || (target.protectedField && target.textFingerprint == null));
      assertFalse(VoiceAccessibilityService.insertExplicit("wrong"));
    });
    assertEquals("before after", fixture.editor.getText().toString());
  }

  public void testDraftEditPreventsAutomaticCommit() throws Exception {
    DestinationGuard.Snapshot initial = eligibleInitial();
    final long[] generation = {0};
    getInstrumentation().runOnMainSync(() -> generation[0] = VoiceController.arm(initial));
    getInstrumentation().runOnMainSync(() -> fixture.editor.append(" changed"));
    Thread.sleep(400);
    getInstrumentation().runOnMainSync(
        () -> assertFalse(VoiceAccessibilityService.deliver(generation[0], "wrong")));
    assertEquals("before after changed", fixture.editor.getText().toString());
    assertEquals(0, fixture.sends);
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
