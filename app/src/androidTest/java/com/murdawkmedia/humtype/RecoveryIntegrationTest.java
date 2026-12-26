package com.murdawkmedia.humtype;
import android.content.Context;
import com.murdawkmedia.humtype.core.AppStyleMode;
import com.murdawkmedia.humtype.core.DestinationGuard;
import android.content.ContextWrapper;
import android.test.InstrumentationTestCase;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.Files;
/** Private generated artifacts only, run on isolated emulator; exercises actual result boundary. */
public final class RecoveryIntegrationTest extends InstrumentationTestCase {
  private Context app;
  protected void setUp() throws Exception {
    super.setUp();
    app = getInstrumentation().getTargetContext();
    getInstrumentation().runOnMainSync(() -> {
      try {
        VoiceController.retireSession();
        VoiceController.endSetup();
        VoiceController.set("Ready", "Fixture");
        VoiceController.arm(null);
        VoiceController.saveResult(app, "previous generated result");
        try (FileOutputStream f = new FileOutputStream(VoiceController.audio(app))) {
          f.write(new byte[44 + 16000]);
        }
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
  }
  protected void tearDown() throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      VoiceController.retireSession();
      VoiceController.endSetup();
      VoiceController.audio(app).delete();
      VoiceController.result(app).delete();
      VoiceController.setCleanupEnabled(app, true);
      VoiceController.guard.cancel();
      VoiceController.set("Ready", "Fixture done");
    });
    super.tearDown();
  }
  private void publish(long generation) {
    publish(generation, "new generated result", false);
  }
  private void publish(long generation, String raw, boolean partial) {
    VoiceController.publishResult(
        app, generation, raw, VoiceController.clean(app, raw), false, false, partial);
  }
  public void testPartialKeepsBoundStyleAndOffersManualDelivery() {
    getInstrumentation().runOnMainSync(() -> {
      DestinationGuard.Snapshot target = new DestinationGuard.Snapshot(
          "com.Slack", 1, "field", 1, false, false);
      AppStyleMode previous = VoiceController.styleMode(app);
      try {
        VoiceController.setStyleMode(app, AppStyleMode.AUTO);
        long g = VoiceController.arm(target);
        publish(g, "All set.", true);
        assertFalse(VoiceController.guard.claimCommit(g, target));
      } finally {
        VoiceController.setStyleMode(app, previous);
      }
    });
    assertEquals("All set", VoiceController.lastResult(app));
    assertEquals("All set.", VoiceController.rawResult(app));
    assertTrue(VoiceController.message().contains("Partial transcript"));
    assertFalse(VoiceController.audio(app).exists());
  }
  public void testSpokenPunctuationSettingChangesTheNextDictation() throws Exception {
    MainActivity screen = (MainActivity) getInstrumentation().startActivitySync(
        new android.content.Intent(app, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      getInstrumentation().runOnMainSync(() -> {
        screen.setRecentsScreenshotEnabled(false);
        java.util.ArrayList<android.view.View> found = new java.util.ArrayList<>();
        screen.openSettings(true);
        android.view.View root = screen.getWindow().getDecorView();
        root.findViewsWithText(found, "Spoken punctuation", android.view.View.FIND_VIEWS_WITH_TEXT);
        android.widget.Switch box = (android.widget.Switch) found.get(0);
        assertFalse(box.isChecked());
        assertEquals("The trial period ends.", VoiceController.clean(app, "The trial period ends.").text());
        box.performClick();
        assertEquals("Done.", VoiceController.clean(app, "Done period").text());
        box.performClick();
        assertEquals("Done period", VoiceController.clean(app, "Done period").text());
        screen.openSettings(false);
        screen.openSettings(true);
        android.view.View body = root;
        android.graphics.Bitmap picture = android.graphics.Bitmap.createBitmap(
            body.getWidth(), body.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(picture);
        canvas.drawColor(Look.GROUND);
        body.draw(canvas);
        try (FileOutputStream f = new FileOutputStream(new File(app.getFilesDir(), "settings.png"))) {
          picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, f);
        } catch (IOException e) {
          throw new RuntimeException(e);
        }
      });
    } finally {
      VoiceController.setPunctuationEnabled(app, false);
      getInstrumentation().runOnMainSync(screen::finish);
    }
  }
  public void testWithdrawnDictationInsertsNothingAndKeepsOriginal() {
    getInstrumentation().runOnMainSync(
        () -> publish(VoiceController.arm(null), "Book the red car, um, scratch that.", false));
    assertEquals("", VoiceController.lastResult(app));
    assertEquals("Book the red car, um, scratch that.", VoiceController.rawResult(app));
    assertTrue(VoiceController.message().contains("took back"));
    assertFalse(VoiceController.audio(app).exists());
  }
  public void testFailedRulesKeepOriginalWording() {
    String unbroken = "a".repeat(5000);
    getInstrumentation().runOnMainSync(() -> publish(VoiceController.arm(null), unbroken, false));
    assertEquals(unbroken, VoiceController.lastResult(app));
    assertTrue(VoiceController.message().contains("original wording"));
  }
  public void testCleanupSavesOriginalAndProcessedBeforeDeletingAudio() {
    getInstrumentation().runOnMainSync(() -> {
      VoiceController.setCleanupEnabled(app, true);
      long g = VoiceController.arm(null);
      publish(g, "Um, send uh the file.", false);
    });
    assertEquals("Send the file.", VoiceController.lastResult(app));
    assertEquals("Um, send uh the file.", VoiceController.rawResult(app));
    assertFalse(VoiceController.audio(app).exists());
  }
  public void testDisabledCleanupAndLegacyResultStayLiteral() throws Exception {
    try (FileOutputStream f = new FileOutputStream(VoiceController.result(app))) {
      f.write("previous plain result".getBytes("UTF-8")); f.getFD().sync();
    }
    assertEquals("previous plain result", VoiceController.lastResult(app));
    assertEquals("previous plain result", VoiceController.rawResult(app));
    getInstrumentation().runOnMainSync(() -> {
      VoiceController.setCleanupEnabled(app, false);
      long g = VoiceController.arm(null);
      publish(g, "Um, literal uh words.", false);
    });
    assertFalse(VoiceController.cleanupEnabled(app));
    assertEquals("Um, literal uh words.", VoiceController.lastResult(app));
    assertEquals(VoiceController.lastResult(app), VoiceController.rawResult(app));
  }
  public void testCanceledLateResultKeepsPreviousTranscript() throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      try {
        long g = VoiceController.arm(null);
        VoiceController.cancel(app);
        publish(g);
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
    assertEquals("previous generated result", VoiceController.lastResult(app));
    assertFalse(VoiceController.audio(app).exists());
  }
  public void testInterruptKeepsRecoverableAudio() throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      try {
        long g = VoiceController.arm(null);
        VoiceController.interrupt(app);
        publish(g);
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
    assertEquals("previous generated result", VoiceController.lastResult(app));
    assertTrue(VoiceController.audio(app).exists());
    assertEquals(16044L, VoiceController.audio(app).length());
  }
  public void testSuccessSavesResultBeforeRemovingAudio() throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      try {
        publish(VoiceController.arm(null));
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
    assertEquals("new generated result", VoiceController.lastResult(app));
    assertFalse(VoiceController.audio(app).exists());
  }
  private void save(int seconds) {
    try (FileOutputStream f = new FileOutputStream(VoiceController.audio(app))) {
      f.write(new byte[44 + 32000 * seconds]);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }
  private void startAndCancel() throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      VoiceController.start(app, null);
      assertTrue("A saved recording must not block the mic", VoiceController.sessionActive());
      VoiceController.cancel(app);
    });
    long deadline = android.os.SystemClock.elapsedRealtime() + 10000;
    while (VoiceController.busy() && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(50);
    assertFalse(VoiceController.busy());
  }
  public void testSavedRecordingsAreSetAsideNewestFirst() throws Exception {
    try {
      for (int seconds = 1; seconds <= 7; seconds++) {
        save(seconds);
        startAndCancel();
      }
      assertEquals("Only the newest are kept", VoiceController.KEEP_SAVED, VoiceController.savedCount(app));
      getInstrumentation().runOnMainSync(() -> VoiceController.discard(app));
      assertEquals(VoiceController.KEEP_SAVED - 1, VoiceController.savedCount(app));
      File[] left = app.getFilesDir().listFiles((dir, name) -> name.startsWith("saved-"));
      java.util.Arrays.sort(left);
      assertEquals("Discard removes the newest", 44 + 32000 * 6, left[left.length - 1].length());
      assertEquals(44 + 32000 * 3, left[0].length());
    } finally {
      getInstrumentation().runOnMainSync(() -> {
        for (int i = 0; i < 8; i++) VoiceController.discard(app);
      });
      assertEquals(0, VoiceController.savedCount(app));
    }
  }
  public void testInterruptionWithoutWordsLeavesNothingBehind() throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      try (FileOutputStream f = new FileOutputStream(VoiceController.audio(app))) {
        f.write(new byte[3000]);
      } catch (IOException e) {
        throw new RuntimeException(e);
      }
      long g = VoiceController.arm(null);
      VoiceController.interrupt(app);
      publish(g);
    });
    assertEquals("Ready", VoiceController.status());
    assertEquals(0, VoiceController.savedCount(app));
  }
  public void testLogIsOffUntilAskedAndNeverHoldsWords() throws Exception {
    assertFalse("Off by default", ProblemLog.enabled());
    ProblemLog.clear(app);
    ProblemLog.add("before");
    assertEquals("", ProblemLog.read(app));
    try {
      ProblemLog.setEnabled(app, true);
      getInstrumentation().runOnMainSync(
          () -> publish(VoiceController.arm(null), "Zebra marmalade, um, xylophone.", false));
      String log = ProblemLog.read(app);
      assertTrue(log, log.contains("Android 1") && log.contains("Transcript ready"));
      for (String word : new String[] {"zebra", "marmalade", "xylophone"})
        assertFalse(log, log.toLowerCase().contains(word));
      for (int i = 0; i < 1500; i++) ProblemLog.add("filler line to pass the size limit, number " + i);
      log = ProblemLog.read(app);
      assertTrue("Must stay small, was " + log.length(), log.length() <= ProblemLog.LIMIT + 200);
      assertTrue("Newest lines stay", log.contains("number 1499"));
    } finally {
      ProblemLog.setEnabled(app, false);
      ProblemLog.clear(app);
    }
    assertEquals("", ProblemLog.read(app));
  }
  public void testSetupAndCaptureCannotOverlap() {
    getInstrumentation().runOnMainSync(() -> {
      assertTrue(VoiceController.beginSetup());
      long g = VoiceController.arm(null);
      VoiceController.start(app, null);
      assertEquals("Downloading model", VoiceController.status());
      assertTrue(VoiceController.busy());
      VoiceController.endSetup();
      VoiceController.set("Ready", "Fixture");
    });
  }
  public void testBusyStateCannotRearmGeneration() throws Exception {
    getInstrumentation().runOnMainSync(() -> {
      try {
        long g = VoiceController.arm(null);
        Field owner = VoiceController.class.getDeclaredField("ownerGeneration");
        owner.setAccessible(true);
        owner.setLong(null, g);
        Field active = VoiceController.class.getDeclaredField("sessionActive");
        active.setAccessible(true);
        active.setBoolean(null, true);
        VoiceController.set("Ready", "Stale UI status");
        assertTrue(VoiceController.busy());
        assertEquals(g, VoiceController.arm(null));
        assertTrue(VoiceController.guard.acceptsResult(g));
        VoiceController.microphoneClosed(g - 1);
        assertTrue(VoiceController.busy());
        VoiceController.retireSession(g - 1);
        assertTrue(VoiceController.busy());
        VoiceController.retireSession(g);
        assertFalse(VoiceController.busy());
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
  }
}
