package com.murphy.localvoice;
import android.content.Context;
import com.murphy.localvoice.core.AppStyleMode;
import com.murphy.localvoice.core.DestinationGuard;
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
          f.write(new byte[100]);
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
          "com.Slack", 1, "field", 1, "a".repeat(64), 0, 0, false, false, true);
      AppStyleMode previous = VoiceController.styleMode(app);
      try {
        VoiceController.setStyleMode(app, AppStyleMode.AUTO);
        long g = VoiceController.arm(target);
        publish(g, "All set.", true);
        assertNull(VoiceController.guard.claimCommit(g, target));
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
        android.view.View root = screen.getWindow().getDecorView();
        root.findViewsWithText(found, "Spoken punctuation", android.view.View.FIND_VIEWS_WITH_TEXT);
        android.widget.CheckBox box = (android.widget.CheckBox) found.get(0);
        assertFalse(box.isChecked());
        assertEquals("The trial period ends.", VoiceController.clean(app, "The trial period ends.").text());
        box.performClick();
        assertEquals("Done.", VoiceController.clean(app, "Done period").text());
        box.performClick();
        assertEquals("Done period", VoiceController.clean(app, "Done period").text());
        android.view.View body = (android.view.View) box.getParent();
        android.graphics.Bitmap picture = android.graphics.Bitmap.createBitmap(
            body.getWidth(), body.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(picture);
        canvas.drawColor(android.graphics.Color.BLACK);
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
    assertEquals(100L, VoiceController.audio(app).length());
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
  public void testExistingRecoveryBlocksNewCapture() {
    getInstrumentation().runOnMainSync(() -> VoiceController.start(app, null));
    assertEquals("Recovery available", VoiceController.status());
    assertEquals(100L, VoiceController.audio(app).length());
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
