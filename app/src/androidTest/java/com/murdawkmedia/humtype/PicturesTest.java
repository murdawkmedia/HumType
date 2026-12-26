package com.murdawkmedia.humtype;
import android.content.*;
import android.graphics.*;
import android.test.InstrumentationTestCase;
import android.view.*;
import com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService;
import java.io.*;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
/** Draws each state into files/pictures for a person to look at. Made-up words only. */
public final class PicturesTest extends InstrumentationTestCase {
  private Context app;
  @Override
  protected void setUp() throws Exception {
    super.setUp();
    app = getInstrumentation().getTargetContext();
    new File(app.getFilesDir(), "pictures").mkdirs();
  }
  private void draw(View view, String name, int ground) {
    Bitmap picture = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(picture);
    canvas.drawColor(ground);
    view.draw(canvas);
    try (FileOutputStream f = new FileOutputStream(new File(app.getFilesDir(), "pictures/" + name + ".png"))) {
      picture.compress(Bitmap.CompressFormat.PNG, 100, f);
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }
  private static void field(Class<?> type, Object on, String name, Object value) {
    try {
      Field f = type.getDeclaredField(name);
      f.setAccessible(true);
      f.set(on, value);
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException(e);
    }
  }
  private static Object read(Object on, String name) throws Exception {
    Field f = VoiceAccessibilityService.class.getDeclaredField(name);
    f.setAccessible(true);
    return f.get(on);
  }
  private void session(boolean active, boolean microphone, String state, String message) {
    getInstrumentation().runOnMainSync(() -> {
      field(VoiceController.class, null, "sessionActive", active);
      field(VoiceController.class, null, "microphoneActive", microphone);
      VoiceController.level = .8f;
      VoiceController.set(state, message);
    });
  }
  public void testAppScreens() throws Exception {
    VoiceController.saveResult(app, "Hey, are we still on for Saturday? I can bring the ladder over around ten.");
    MainActivity screen = (MainActivity) getInstrumentation().startActivitySync(
        new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      getInstrumentation().runOnMainSync(() -> screen.setRecentsScreenshotEnabled(false));
      View body = screen.getWindow().getDecorView();
      session(false, false, "Ready", "Tap a text field to show the dictation button.");
      Thread.sleep(900);
      getInstrumentation().runOnMainSync(() -> draw(body, "app-ready", Look.GROUND));
      getInstrumentation().runOnMainSync(() -> screen.openSettings(true));
      Thread.sleep(900);
      getInstrumentation().runOnMainSync(() -> {
        ViewGroup pages = (ViewGroup) ((ViewGroup) screen.findViewById(android.R.id.content)).getChildAt(0);
        draw(((ViewGroup) pages.getChildAt(1)).getChildAt(0), "app-settings", Look.GROUND);
        screen.openSettings(false);
      });
      android.app.AlertDialog[] log = {null};
      ProblemLog.setEnabled(app, true);
      ProblemLog.add("Button shown in com.example.chat");
      ProblemLog.add("Mic: START");
      getInstrumentation().runOnMainSync(() -> log[0] = screen.showLog());
      Thread.sleep(900);
      getInstrumentation().runOnMainSync(() -> {
        draw(log[0].getWindow().getDecorView(), "app-log", Look.GROUND);
        log[0].dismiss();
        View icon = new View(app);
        icon.setBackground(app.getApplicationInfo().loadIcon(app.getPackageManager()));
        icon.layout(0, 0, 432, 432);
        draw(icon, "icon", 0xffe8e8e8);
      });
      ProblemLog.setEnabled(app, false);
      ProblemLog.clear(app);
      session(true, true, "Listening", "Tap to stop, or let go if you are holding.");
      speak();
      getInstrumentation().runOnMainSync(() -> draw(body, "app-listening", Look.GROUND));
      session(true, false, "Transcribing", "Turning your words into text on this phone…");
      Thread.sleep(900);
      getInstrumentation().runOnMainSync(() -> draw(body, "app-working", Look.GROUND));
      session(false, false, "Recovery available", "The microphone changed. The recording is saved, and the mic still works.");
      try (FileOutputStream f = new FileOutputStream(VoiceController.audio(app))) { f.write(new byte[50000]); }
      Thread.sleep(900);
      getInstrumentation().runOnMainSync(() -> draw(body, "app-saved", Look.GROUND));
      VoiceController.audio(app).delete();
      VoiceController.result(app).delete();
      session(false, false, "Ready", "Ready for dictation.");
      Object service = ((WeakReference<?>) read(null, "instance")).get();
      field(VoiceAccessibilityService.class, null, "instance", new WeakReference<>(null));
      Thread.sleep(900);
      getInstrumentation().runOnMainSync(() -> draw(body, "app-setup", Look.GROUND));
      field(VoiceAccessibilityService.class, null, "instance", new WeakReference<>(service));
    } finally {
      session(false, false, "Ready", "Fixture done");
      VoiceController.audio(app).delete();
      VoiceController.result(app).delete();
      getInstrumentation().runOnMainSync(screen::finish);
    }
  }
  public void testFloatingButton() throws Exception {
    FixtureActivity fixture = (FixtureActivity) getInstrumentation().startActivitySync(
        new Intent(app, FixtureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      View bubble = null;
      for (int i = 0; i < 30 && (bubble == null || !bubble.isAttachedToWindow()); i++) {
        Thread.sleep(700);
        getInstrumentation().runOnMainSync(() -> fixture.getSystemService(
            android.view.inputmethod.InputMethodManager.class).showSoftInput(fixture.editor, 0));
        bubble = (View) read(((WeakReference<?>) read(null, "instance")).get(), "bubble");
      }
      assertNotNull("Floating mic must be visible", bubble);
      View shown = bubble;
      snap(shown, "bubble-1-ready", false, false, "Ready");
      snap(shown, "bubble-2-starting", true, true, "Starting");
      snap(shown, "bubble-3-listening", true, true, "Listening");
      snap(shown, "bubble-4-working", true, false, "Transcribing");
      session(false, false, "Ready", "Fixture");
      getInstrumentation().runOnMainSync(() -> VoiceAccessibilityService.say("No words heard"));
      Thread.sleep(700);
      getInstrumentation().runOnMainSync(() -> draw(shown, "bubble-5-message", 0xffe8e8e8));
      VoiceController.saveResult(app, "Hello there.");
      Thread.sleep(4500);
      getInstrumentation().runOnMainSync(() -> VoiceAccessibilityService.offerCopy(true));
      Thread.sleep(700);
      getInstrumentation().runOnMainSync(() -> draw(shown, "bubble-6-insert", 0xffe8e8e8));
      app.getSharedPreferences("bubble", 0).edit().putInt("size", 160).commit();
      snap(shown, "bubble-7-largest", true, true, "Listening");
    } finally {
      session(false, false, "Ready", "Fixture done");
      app.getSharedPreferences("bubble", 0).edit().remove("size").commit();
      getInstrumentation().runOnMainSync(() -> VoiceAccessibilityService.offerCopy(false));
      VoiceController.result(app).delete();
      getInstrumentation().runOnMainSync(fixture::finish);
    }
  }
  /** A moving level, like a voice. */
  private void speak() throws Exception {
    for (int i = 0; i < 60; i++) {
      VoiceController.level = (float) Math.abs(Math.sin(i * .55) * Math.sin(i * .17 + .4)) * .9f + .08f;
      Thread.sleep(30);
    }
  }
  private void snap(View bubble, String name, boolean active, boolean microphone, String state) throws Exception {
    session(active, microphone, state, "Fixture");
    speak();
    getInstrumentation().runOnMainSync(() -> draw(bubble, name, 0xffe8e8e8));
  }
}
