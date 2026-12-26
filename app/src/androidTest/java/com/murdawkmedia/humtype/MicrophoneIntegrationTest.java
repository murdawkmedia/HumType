package com.murdawkmedia.humtype;
import android.app.UiAutomation;
import android.content.Intent;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.MotionEvent;
import android.view.View;
import com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService;
import java.io.*;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
/** Real Android virtual capture from user bubble taps; no physical/personal audio. */
public final class MicrophoneIntegrationTest extends InstrumentationTestCase {
  private FixtureActivity fixture;
  @Override
  protected void setUp() throws Exception {
    super.setUp();
    ProblemLog.clear(getInstrumentation().getTargetContext());
    ProblemLog.setEnabled(getInstrumentation().getTargetContext(), true);
    fixture = (FixtureActivity) getInstrumentation().startActivitySync(
        new Intent(getInstrumentation().getTargetContext(), FixtureActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    Thread.sleep(2000);
    assertTrue(VoiceAccessibilityService.connected());
  }
  @Override
  protected void tearDown() throws Exception {
    getInstrumentation().runOnMainSync(() -> VoiceController.cancel(fixture));
    waitUntilIdle();
    getInstrumentation().runOnMainSync(() -> {
      for (int i = 0; i < 6; i++) VoiceController.discard(fixture);
      VoiceController.audio(fixture).delete();
      VoiceController.set("Ready", "Fixture done");
      fixture.finish();
    });
    ProblemLog.setEnabled(fixture, false);
    ProblemLog.clear(fixture);
    super.tearDown();
  }
  private void waitUntilIdle() throws Exception {
    long deadline = SystemClock.elapsedRealtime() + 60000;
    while (VoiceController.busy() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50);
    assertFalse("Session must end", VoiceController.busy());
    Thread.sleep(700); // Past the double-tap guard.
  }
  /** Middle of the floating mic once it is on screen, or null. */
  private int[] findMic() {
    final int[][] found = {null};
    getInstrumentation().runOnMainSync(() -> {
      try {
        Field ref = VoiceAccessibilityService.class.getDeclaredField("instance");
        ref.setAccessible(true);
        Object service = ((WeakReference<?>) ref.get(null)).get();
        Field m = VoiceAccessibilityService.class.getDeclaredField("mic");
        m.setAccessible(true);
        View mic = service == null ? null : (View) m.get(service);
        if (mic == null || !mic.isAttachedToWindow() || mic.getWidth() == 0) return;
        int[] at = new int[2];
        mic.getLocationOnScreen(at);
        found[0] = new int[] {at[0] + mic.getWidth() / 2, at[1] + mic.getHeight() / 2};
      } catch (ReflectiveOperationException e) {
        throw new RuntimeException(e);
      }
    });
    return found[0];
  }
  private void pressMic(long heldMs) throws Exception {
    long deadline = SystemClock.elapsedRealtime() + 20000;
    while (findMic() == null && SystemClock.elapsedRealtime() < deadline) {
      // A busy emulator can close the keyboard, and the button goes with it.
      getInstrumentation().runOnMainSync(() -> {
        fixture.editor.requestFocus();
        fixture.getSystemService(android.view.inputmethod.InputMethodManager.class)
            .showSoftInput(fixture.editor, 0);
      });
      Thread.sleep(700);
    }
    int[] xy = findMic();
    assertNotNull("Floating mic must be visible\n" + ProblemLog.read(fixture), xy);
    ProblemLog.add("Test presses " + xy[0] + "," + xy[1] + " for " + heldMs + " ms");
    UiAutomation automation = getInstrumentation().getUiAutomation(
        UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    long down = SystemClock.uptimeMillis();
    send(automation, MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, xy[0], xy[1], 0));
    Thread.sleep(heldMs);
    send(automation, MotionEvent.obtain(
        down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, xy[0], xy[1], 0));
  }
  private void send(UiAutomation automation, MotionEvent event) {
    try {
      assertTrue(automation.injectInputEvent(event, true));
    } finally {
      event.recycle();
    }
  }
  private void assertListening(String why) throws Exception {
    long deadline = SystemClock.elapsedRealtime() + 10000;
    while (!VoiceController.status().equals("Listening") && SystemClock.elapsedRealtime() < deadline)
      Thread.sleep(100);
    if (!VoiceController.status().equals("Listening"))
      fail(why + ", but: " + VoiceController.status() + ", " + VoiceController.message() + "\n"
          + ProblemLog.read(fixture));
    assertTrue(VoiceController.isRecording());
  }
  public void testBubbleStartsMicrophoneAndCancelClosesIt() throws Exception {
    pressMic(60);
    assertListening("Bubble must start actual first-frame capture");
    getInstrumentation().runOnMainSync(() -> VoiceController.cancel(fixture));
    waitUntilIdle();
    assertFalse("Microphone flag must close", VoiceController.isRecording());
    assertFalse("Explicit Cancel discards only this generated capture",
        VoiceController.audio(fixture).exists());
  }
  /** The end of the last word must not be cut off by the tap. */
  public void testKeepsListeningBrieflyAfterStop() throws Exception {
    pressMic(60);
    assertListening("First tap must record");
    Thread.sleep(1500);
    pressMic(60);
    Thread.sleep(150);
    assertEquals("Finishing", VoiceController.status());
    assertTrue("The microphone must still be open", VoiceController.isRecording());
    waitUntilIdle();
    String log = ProblemLog.read(fixture);
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("Listened (\\d+) ms after stop").matcher(log);
    assertTrue(log, m.find());
    int after = Integer.parseInt(m.group(1));
    assertTrue(log, after >= 500 && after < 900);
  }
  public void testMicStillWorksAfterADictationWithNoWords() throws Exception {
    pressMic(60);
    assertListening("First tap must record");
    Thread.sleep(1500);
    pressMic(60);
    waitUntilIdle();
    pressMic(60);
    assertListening("The mic must work again after silence");
  }
  public void testMicStillWorksAfterAPressHeldTooLong() throws Exception {
    pressMic(380);
    waitUntilIdle();
    assertEquals("Ready", VoiceController.status());
    assertFalse("Nothing worth saving", VoiceController.audio(fixture).exists());
    pressMic(60);
    assertListening("The mic must work again after a short hold");
  }
  private String shell(String command) throws Exception {
    UiAutomation automation = getInstrumentation().getUiAutomation(
        UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    try (InputStream out = new android.os.ParcelFileDescriptor.AutoCloseInputStream(
        automation.executeShellCommand(command))) {
      return new String(out.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
    }
  }
  /** The person's route: Android's own shortcut, with the keyboard closed and no button to tap. */
  public void testVolumeKeysStartAndStopWithoutTheButton() throws Exception {
    String target = fixture.getPackageName() + "/" + ShortcutActivity.class.getName();
    String keys = "input keycombination -t 3600 KEYCODE_VOLUME_UP KEYCODE_VOLUME_DOWN";
    shell("settings put secure accessibility_shortcut_dialog_shown 1");
    shell("settings put secure accessibility_shortcut_target_service " + target);
    try {
      getInstrumentation().runOnMainSync(() -> fixture.getSystemService(
          android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(
              fixture.editor.getWindowToken(), 0));
      Thread.sleep(1500);
      assertNull("The button must be hidden", findMic());
      shell(keys);
      assertListening("The shortcut must start dictation");
      Thread.sleep(500);
      assertNotNull("The button must show while it listens", findMic());
      shell(keys);
      waitUntilIdle();
      String log = ProblemLog.read(fixture);
      assertTrue(log, log.contains("ms after stop"));
    } finally {
      shell("settings delete secure accessibility_shortcut_target_service");
    }
  }
  /** Otherwise any app could make this one listen. User 2000, because root may open anything. */
  public void testOtherAppsCannotUseTheShortcut() throws Exception {
    UiAutomation automation = getInstrumentation().getUiAutomation(
        UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    android.os.ParcelFileDescriptor[] pipes = automation.executeShellCommandRwe(
        "su 2000 am start -n " + fixture.getPackageName() + "/" + ShortcutActivity.class.getName());
    pipes[0].close();
    pipes[1].close();
    try (InputStream errors = new android.os.ParcelFileDescriptor.AutoCloseInputStream(pipes[2])) {
      String refused = new String(errors.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
      assertTrue(refused, refused.contains("requires android.permission.BIND_ACCESSIBILITY_SERVICE"));
    }
    Thread.sleep(2500);
    assertFalse(VoiceController.busy());
    assertFalse(ProblemLog.read(fixture).contains("Shortcut used"));
  }
  public void testShakyTapsCountOnce() throws Exception {
    android.content.SharedPreferences bubble = fixture.getSharedPreferences("bubble", 0);
    bubble.edit().putBoolean("steady", true).putInt("size", 160).commit();
    try {
      getInstrumentation().runOnMainSync(() -> fixture.getSystemService(
          android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(
              fixture.editor.getWindowToken(), 0)); // The button reads its settings when it appears.
      Thread.sleep(1500);
      pressMic(900);
      assertListening("A long press must count as a tap");
      Thread.sleep(200);
      pressMic(60);
      Thread.sleep(400);
      assertEquals("Listening", VoiceController.status());
      Thread.sleep(800);
      pressMic(900);
      waitUntilIdle();
      String log = ProblemLog.read(fixture);
      assertTrue(log, log.contains("ms after stop"));
    } finally {
      bubble.edit().remove("steady").remove("size").commit();
    }
  }
  public void testSilenceBeforeTheFirstWordsNeverStops() throws Exception {
    VoiceController.setStopAfterQuiet(fixture, 3);
    try {
      pressMic(60);
      assertListening("First tap must record");
      Thread.sleep(5000);
      assertEquals("Listening", VoiceController.status());
    } finally {
      VoiceController.setStopAfterQuiet(fixture, 0);
    }
  }
  /** The button changes width with every message, and must stay where it can be tapped. */
  public void testButtonStaysAtItsEdgeAndTakesTaps() throws Exception {
    int screen = fixture.getWindowManager().getCurrentWindowMetrics().getBounds().width();
    try {
      for (boolean left : new boolean[] {false, true}) {
        if (left) dragMic(-screen * 3 / 4);
        for (int round = 0; round < 3; round++) {
          getInstrumentation().runOnMainSync(() -> VoiceAccessibilityService.say("A message that is quite wide"));
          Thread.sleep(500);
          getInstrumentation().runOnMainSync(() -> fixture.getSystemService(
              android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(fixture.editor.getWindowToken(), 0));
          Thread.sleep(4500);
          pressMic(60);
          assertListening("Round " + round + (left ? " left" : " right"));
          int x = findMic()[0];
          assertTrue("Mic at " + x + " of " + screen, left ? x < screen / 5 : x > screen * 4 / 5);
          getInstrumentation().runOnMainSync(() -> VoiceController.cancel(fixture));
          waitUntilIdle();
        }
      }
    } finally {
      dragMic(screen * 3 / 4);
    }
  }
  private void dragMic(int by) throws Exception {
    int[] at = findMic();
    if (at == null) return;
    UiAutomation automation = getInstrumentation().getUiAutomation(
        UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    long down = SystemClock.uptimeMillis();
    send(automation, MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, at[0], at[1], 0));
    for (int i = 1; i <= 10; i++) {
      Thread.sleep(16);
      send(automation, MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, at[0] + by * i / 10, at[1], 0));
    }
    send(automation, MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, at[0] + by, at[1], 0));
    Thread.sleep(600);
  }
  public void testMicStillWorksWithASavedRecording() throws Exception {
    try (FileOutputStream f = new FileOutputStream(VoiceController.audio(fixture))) {
      f.write(new byte[44 + 32000]);
    }
    pressMic(60);
    assertListening("A saved recording must not block the mic");
    getInstrumentation().runOnMainSync(() -> VoiceController.cancel(fixture));
    waitUntilIdle();
    File[] kept = fixture.getFilesDir().listFiles((dir, name) -> name.startsWith("saved-"));
    assertEquals("The older recording must still be there", 1, kept.length);
    assertEquals(44 + 32000, kept[0].length());
  }
}
