package com.murphy.localvoice;

import android.content.*;
import android.os.*;
import com.murphy.localvoice.accessibility.VoiceAccessibilityService;
import com.murphy.localvoice.core.DestinationGuard;
import com.murphy.localvoice.core.HesitationCleanup;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Main-thread session coordinator. Never stores editor text or submits an editor action. */
public final class VoiceController {
  public static final DestinationGuard guard = new DestinationGuard();
  private static volatile String state = "Ready";
  private static volatile String message = "Tap a text field to show the dictation button.";
  private static long armedGeneration;
  private static boolean armed;
  private static boolean keepAudio;
  private static volatile boolean setupActive, sessionActive, microphoneActive;
  private static volatile long ownerGeneration = -1;
  public static final Handler MAIN = new Handler(Looper.getMainLooper());
  private VoiceController() {}
  public static boolean cleanupEnabled(Context c) {
    return c.getSharedPreferences("dictation", Context.MODE_PRIVATE).getBoolean("cleanEnglishFillers", true);
  }
  public static void setCleanupEnabled(Context c, boolean enabled) {
    c.getSharedPreferences("dictation", Context.MODE_PRIVATE).edit().putBoolean("cleanEnglishFillers", enabled).apply();
  }
  public static String status() {
    return state;
  }
  public static String message() {
    return message;
  }
  public static boolean isRecording() {
    return microphoneActive;
  }
  public static boolean busy() {
    return setupActive || sessionActive;
  }
  public static synchronized boolean beginSetup() {
    if (busy())
      return false;
    setupActive = true;
    set("Downloading model", "Preparing the offline model…");
    return true;
  }
  public static synchronized void endSetup() {
    setupActive = false;
  }
  public static synchronized long arm(DestinationGuard.Snapshot target) {
    if (busy())
      return armedGeneration;
    armedGeneration = guard.bind(target);
    armed = true;
    keepAudio = false;
    return armedGeneration;
  }
  public static synchronized void start(Context context, DestinationGuard.Snapshot target) {
    if (busy())
      return;
    if (audio(context).exists()) {
      set("Recovery available", "Retry or discard the saved recording before starting another.");
      return;
    }
    if (!armed)
      arm(target);
    armed = false;
    ownerGeneration = armedGeneration;
    sessionActive = true;
    microphoneActive = true;
    set("Starting", "Opening the microphone…");
    try {
      context.startForegroundService(new Intent(context, CaptureService.class)
              .setAction("START")
              .putExtra("generation", armedGeneration));
    } catch (RuntimeException e) {
      retireSession();
      set("Start from app",
          "Android requires a visible start. Open Local Voice and tap Start dictation.");
      guard.cancel();
      try {
        context.startActivity(
            new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      } catch (RuntimeException ignored) {
      }
    }
  }
  public static synchronized void stop(Context c) {
    if (isRecording())
      c.startService(new Intent(c, CaptureService.class).setAction("STOP"));
  }
  public static boolean keepInterruptedAudio() {
    return keepAudio;
  }
  public static synchronized void cancel(Context c) {
    if (setupActive)
      return;
    keepAudio = false;
    guard.cancel();
    armed = false;
    if (busy())
      c.startService(new Intent(c, CaptureService.class).setAction("CANCEL"));
    else
      set("Ready", "Ready for dictation.");
  }
  public static synchronized void interrupt(Context c) {
    if (setupActive)
      return;
    keepAudio = true;
    guard.cancel();
    armed = false;
    if (busy())
      c.startService(new Intent(c, CaptureService.class).setAction("INTERRUPT"));
  }
  public static synchronized void retry(Context c) {
    if (busy() || !audio(c).exists())
      return;
    arm(null);
    armed = false;
    ownerGeneration = armedGeneration;
    sessionActive = true;
    microphoneActive = false;
    set("Loading model", "Retrying saved audio offline…");
    try {
      c.startForegroundService(new Intent(c, CaptureService.class)
              .setAction("RETRY")
              .putExtra("generation", armedGeneration));
    } catch (RuntimeException e) {
      retireSession();
      set("Retry failed", "Open Local Voice and try again.");
    }
  }
  public static synchronized void discard(Context c) {
    if (busy())
      return;
    if (audio(c).exists() && !audio(c).delete()) {
      set("Recovery available", "Could not remove saved audio.");
      return;
    }
    set("Ready", "Saved recording discarded.");
  }
  public static synchronized void microphoneClosed(long generation) {
    if (ownerGeneration == generation)
      microphoneActive = false;
  }
  public static synchronized void retireSession() {
    retireSession(ownerGeneration);
  }
  public static synchronized void retireSession(long generation) {
    if (ownerGeneration == generation) {
      sessionActive = false;
      microphoneActive = false;
      ownerGeneration = -1;
    }
  }
  public static void set(String next, String detail) {
    state = next;
    message = detail;
  }
  public static File audio(Context c) {
    return new File(c.getFilesDir(), "recovery.wav");
  }
  public static File result(Context c) {
    return new File(c.getFilesDir(), "last-result.txt");
  }
  public static String lastResult(Context c) {
    return savedText(c, false);
  }
  public static String rawResult(Context c) {
    return savedText(c, true);
  }
  private static final String RESULT_HEADER = "LOCAL_VOICE_RESULT_V1\n";
  private static String savedText(Context c, boolean raw) {
    try {
      File f = result(c);
      if (f.length() > 1600000)
        return "";
      try (FileInputStream in = new FileInputStream(f);
          ByteArrayOutputStream out = new ByteArrayOutputStream()) {
        byte[] bytes = new byte[4096];
        int n;
        while ((n = in.read(bytes)) != -1) {
          if (out.size() + n > 1600000)
            return "";
          out.write(bytes, 0, n);
        }
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        if (!text.startsWith(RESULT_HEADER)) return text; // Alpha1 plain text.
        JSONObject record = new JSONObject(text.substring(RESULT_HEADER.length()));
        if (record.getInt("schemaVersion") != 1) return "";
        return record.getString(raw ? "raw" : "text");
      }
    } catch (IOException | JSONException e) {
      return "";
    }
  }
  /** Main-thread durable result boundary, separate from Service retirement. */
  static void publishResult(
      Context context, long generation, String result, boolean cancelled, boolean interrupted) {
    File wav = audio(context);
    if (interrupted || keepInterruptedAudio()) {
      set("Recovery available",
          "Dictation interrupted. Saved audio is available for Retry or Discard.");
      return;
    }
    if (cancelled || !guard.acceptsResult(generation)) {
      if (wav.exists())
        wav.delete();
      set("Ready", "Dictation cancelled. Previous transcript kept.");
      return;
    }
    try {
      String cleaned = HesitationCleanup.process(result, cleanupEnabled(context));
      saveResult(context, cleaned, result);
      if (!wav.delete())
        throw new IOException("AUDIO_REMOVE_FAILED");
      boolean requested = VoiceAccessibilityService.deliver(generation, cleaned);
      set("Ready",
          requested
              ? "Insert requested. Nothing was sent."
              : "Transcript ready. Return to your text field to Insert, or Copy from Local Voice.");
    } catch (IOException e) {
      set("Recovery available",
          "Result could not be finalized. Saved audio is available for Retry or Discard.");
    }
  }
  static void saveResult(Context c, String text) throws IOException {
    saveResult(c, text, text);
  }
  private static void saveResult(Context c, String text, String raw) throws IOException {
    byte[] data;
    try {
      if (text.getBytes(StandardCharsets.UTF_8).length > 256000 || raw.getBytes(StandardCharsets.UTF_8).length > 256000)
        throw new IOException("RESULT_LIMIT");
      data = (RESULT_HEADER + new JSONObject().put("schemaVersion", 1).put("text", text).put("raw", raw)).getBytes(StandardCharsets.UTF_8);
    } catch (JSONException e) { throw new IOException("RESULT_FORMAT", e); }
    if (data.length > 1600000) throw new IOException("RESULT_LIMIT");
    File f = new File(c.getFilesDir(), "last-result.tmp");
    try (FileOutputStream s = new FileOutputStream(f)) {
      s.write(data);
      s.getFD().sync();
    }
    if (!f.renameTo(result(c)))
      throw new IOException("Result save failed");
  }
}
