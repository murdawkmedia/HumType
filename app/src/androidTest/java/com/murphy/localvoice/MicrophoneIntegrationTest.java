package com.murphy.localvoice;
import android.app.UiAutomation;
import android.content.Intent;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.MotionEvent;
import android.view.View;
import com.murphy.localvoice.accessibility.VoiceAccessibilityService;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
/** Real Android virtual capture from a user bubble tap; no physical/personal audio. */
public final class MicrophoneIntegrationTest extends InstrumentationTestCase {
  public void testBubbleStartsMicrophoneAndCancelClosesIt() throws Exception {
    FixtureActivity fixture = (FixtureActivity) getInstrumentation().startActivitySync(
        new Intent(getInstrumentation().getTargetContext(), FixtureActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      Thread.sleep(2000);
      assertTrue(VoiceAccessibilityService.connected());
      final int[] xy = new int[2];
      getInstrumentation().runOnMainSync(() -> {
        try {
          Field ref = VoiceAccessibilityService.class.getDeclaredField("instance");
          ref.setAccessible(true);
          Object service = ((WeakReference<?>) ref.get(null)).get();
          Field m = VoiceAccessibilityService.class.getDeclaredField("mic");
          m.setAccessible(true);
          View mic = (View) m.get(service);
          assertNotNull("Floating mic must be visible", mic);
          mic.getLocationOnScreen(xy);
          xy[0] += mic.getWidth() / 2;
          xy[1] += mic.getHeight() / 2;
        } catch (Exception e) {
          throw new RuntimeException(e);
        }
      });
      UiAutomation automation = getInstrumentation().getUiAutomation(
          UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
      long now = SystemClock.uptimeMillis();
      MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, xy[0], xy[1], 0),
                  up = MotionEvent.obtain(now, now + 100, MotionEvent.ACTION_UP, xy[0], xy[1], 0);
      try {
        assertTrue(automation.injectInputEvent(down, true));
        assertTrue(automation.injectInputEvent(up, true));
      } finally {
        down.recycle();
        up.recycle();
      }
      long deadline = SystemClock.elapsedRealtime() + 10000;
      while (
          !VoiceController.status().equals("Listening") && SystemClock.elapsedRealtime() < deadline)
        Thread.sleep(100);
      assertEquals(
          "Bubble must start actual first-frame capture", "Listening", VoiceController.status());
      assertTrue(VoiceController.isRecording());
      getInstrumentation().runOnMainSync(() -> VoiceController.cancel(fixture));
      deadline = SystemClock.elapsedRealtime() + 5000;
      while (VoiceController.busy() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50);
      assertFalse("Cancel must retire capture", VoiceController.busy());
      assertFalse("Microphone flag must close", VoiceController.isRecording());
      assertFalse("Explicit Cancel discards only this generated capture",
          VoiceController.audio(fixture).exists());
    } finally {
      getInstrumentation().runOnMainSync(() -> {
        VoiceController.cancel(fixture);
        fixture.finish();
      });
    }
  }
}
