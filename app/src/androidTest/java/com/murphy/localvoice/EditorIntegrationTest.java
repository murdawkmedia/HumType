package com.murphy.localvoice;
import android.content.Intent;
import android.test.InstrumentationTestCase;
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
