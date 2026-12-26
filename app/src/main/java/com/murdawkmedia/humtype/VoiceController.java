package com.murdawkmedia.humtype;

import android.content.*;
import android.os.*;
import com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService;
import com.murdawkmedia.humtype.core.DestinationGuard;
import com.murdawkmedia.humtype.core.AppCategory;
import com.murdawkmedia.humtype.core.AppStyleApplier;
import com.murdawkmedia.humtype.core.AppStyleMode;
import com.murdawkmedia.humtype.core.CleanupLevel;
import com.murdawkmedia.humtype.core.PersonalDictionary;
import com.murdawkmedia.humtype.core.TextPostProcessor;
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
  /** Loudness of the open microphone from 0 to 1, for the moving ring only. */
  static volatile float level;
  public static final Handler MAIN = new Handler(Looper.getMainLooper());
  private VoiceController() {}
  private static SharedPreferences preferences(Context c) {
    return c.getSharedPreferences("dictation", Context.MODE_PRIVATE);
  }
  public static AppStyleMode styleMode(Context c) {
    try {
      return AppStyleMode.valueOf(preferences(c).getString("styleMode", "AUTO"));
    } catch (IllegalArgumentException invalid) {
      return AppStyleMode.AUTO;
    }
  }
  public static void setStyleMode(Context c, AppStyleMode mode) {
    preferences(c).edit().putString("styleMode", mode.name()).apply();
  }
  public static boolean copy(Context c, String text) {
    if (text.isEmpty()) return false;
    ClipData clip = ClipData.newPlainText("HumType", text);
    PersistableBundle extras = new PersistableBundle();
    extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
    clip.getDescription().setExtras(extras);
    try {
      c.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
      VoiceAccessibilityService.offerCopy(false);
      return true;
    } catch (RuntimeException unavailable) {
      set("Ready", "Clipboard unavailable. The transcript is still saved.");
      return false;
    }
  }
  public static CleanupLevel cleanupLevel(Context c) {
    SharedPreferences prefs = preferences(c);
    return CleanupLevel.fromPreferences(prefs.getString("cleanupLevel", null),
        prefs.getBoolean("cleanEnglishFillers", true));
  }
  public static void setCleanupLevel(Context c, CleanupLevel level) {
    preferences(c).edit().putString("cleanupLevel", level.key)
        .putBoolean("cleanEnglishFillers", level == CleanupLevel.LIGHT).apply();
  }
  public static boolean cleanupEnabled(Context c) {
    return cleanupLevel(c) == CleanupLevel.LIGHT;
  }
  public static void setCleanupEnabled(Context c, boolean enabled) {
    setCleanupLevel(c, enabled ? CleanupLevel.LIGHT : CleanupLevel.NONE);
  }
  public static boolean backtrackEnabled(Context c) {
    return preferences(c).getBoolean("backtrackEnabled", true);
  }
  public static void setBacktrackEnabled(Context c, boolean enabled) {
    preferences(c).edit().putBoolean("backtrackEnabled", enabled).apply();
  }
  public static boolean punctuationEnabled(Context c) {
    return preferences(c).getBoolean("spokenPunctuation", false);
  }
  public static void setPunctuationEnabled(Context c, boolean enabled) {
    preferences(c).edit().putBoolean("spokenPunctuation", enabled).apply();
  }
  /** Seconds of quiet that end a dictation without a tap, or 0 to wait for the tap. */
  public static int stopAfterQuiet(Context c) {
    return preferences(c).getInt("stopAfterQuiet", 0);
  }
  public static void setStopAfterQuiet(Context c, int seconds) {
    preferences(c).edit().putInt("stopAfterQuiet", seconds).apply();
  }
  public static PersonalDictionary dictionary(Context c) {
    try {
      return PersonalDictionary.fromJson(preferences(c).getString("personalDictionary", "[]"));
    } catch (IllegalArgumentException invalid) {
      return PersonalDictionary.EMPTY;
    }
  }
  /** Entries made on this phone win over shared ones. Reads a file, so not for the main thread. */
  static PersonalDictionary effectiveDictionary(Context c) {
    return dictionary(c).over(SharedDictionary.load(c));
  }
  public static void setDictionary(Context c, PersonalDictionary dictionary) {
    preferences(c).edit().putString("personalDictionary", dictionary.toJson()).apply();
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
  public static boolean sessionActive() {
    return sessionActive;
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
    if (!setAside(context)) {
      set("Recovery available", "Could not move the saved recording. Retry or discard it first.");
      VoiceAccessibilityService.say("Open HumType");
      return;
    }
    if (!armed)
      arm(target);
    armed = false;
    ownerGeneration = armedGeneration;
    sessionActive = true;
    microphoneActive = true;
    set("Starting", "Opening the microphone…");
    SharedDictionary.refresh(context, 15 * 60_000);
    try {
      context.startForegroundService(new Intent(context, CaptureService.class)
              .setAction("START")
              .putExtra("generation", armedGeneration));
    } catch (RuntimeException e) {
      ProblemLog.add("Service start refused: " + e.getClass().getSimpleName());
      retireSession();
      set("Start from app",
          "Android wants dictation started here this time. Tap the mic in HumType.");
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
    if (busy() || !bringBack(c))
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
      set("Retry failed", "Open HumType and try again.");
    }
  }
  public static synchronized void discard(Context c) {
    if (busy())
      return;
    if (bringBack(c) && !audio(c).delete()) {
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
    if (!next.equals("Downloading model") && !(next.equals(state) && detail.equals(message)))
      ProblemLog.add(next + ": " + detail);
    state = next;
    message = detail;
  }
  static float level() {
    return microphoneActive ? level : 0;
  }
  /** The recording in progress, or the newest one that still needs Retry or Discard. */
  public static File audio(Context c) {
    return new File(c.getFilesDir(), "recovery.wav");
  }
  static final int KEEP_SAVED = 5;
  /** Older saved recordings, oldest first. */
  private static File[] saved(Context c) {
    File[] files = c.getFilesDir().listFiles(
        (dir, name) -> name.startsWith("saved-") && name.endsWith(".wav"));
    if (files == null) return new File[0];
    java.util.Arrays.sort(files);
    return files;
  }
  public static int savedCount(Context c) {
    return saved(c).length + (audio(c).exists() ? 1 : 0);
  }
  /** A saved recording must never stop the microphone, so a new one moves it out of the way. */
  private static boolean setAside(Context c) {
    File current = audio(c);
    if (!current.exists() || !worthKeeping(c)) return true;
    File[] older = saved(c);
    if (!current.renameTo(new File(c.getFilesDir(),
            String.format(java.util.Locale.ROOT, "saved-%015d.wav", System.currentTimeMillis()))))
      return false;
    for (int i = 0; i <= older.length - KEEP_SAVED; i++) {
      older[i].delete();
      ProblemLog.add("Oldest saved recording removed, more than " + KEEP_SAVED);
    }
    return true;
  }
  private static boolean bringBack(Context c) {
    File[] older = saved(c);
    return audio(c).exists()
        || (older.length > 0 && older[older.length - 1].renameTo(audio(c)));
  }
  /** Under half a second holds no words. Removes it, so only real speech asks for attention. */
  static boolean worthKeeping(Context c) {
    File wav = audio(c);
    if (wav.length() >= 44 + 16000) return true;
    wav.delete();
    return false;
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
  /** Safe off the main thread, where a long dictation would stall the app. */
  static TextPostProcessor.Result clean(Context context, String raw) {
    DestinationGuard.Snapshot target = guard.target();
    // Untargeted app dictation and recovery keep layout for Copy. Explicit
    // insertion always checks the actual editor again before commitText.
    return AppStyleApplier.process(raw, new TextPostProcessor.Options(
        cleanupLevel(context), backtrackEnabled(context), punctuationEnabled(context),
        target == null || target.multiLine, effectiveDictionary(context)),
        target == null ? AppCategory.OTHER : target.category, styleMode(context));
  }
  static void publishResult(Context context, long generation, String result,
      TextPostProcessor.Result cleaned, boolean cancelled, boolean interrupted, boolean partial) {
    File wav = audio(context);
    if (interrupted || keepInterruptedAudio()) {
      reportInterrupted(context);
      return;
    }
    if (cancelled || !guard.acceptsResult(generation)) {
      if (wav.exists())
        wav.delete();
      set("Ready", "Dictation cancelled. Previous transcript kept.");
      return;
    }
    try {
      saveResult(context, cleaned.text(), result);
      VoiceAccessibilityService.selectOriginal(false);
      if (!wav.delete())
        throw new IOException("AUDIO_REMOVE_FAILED");
      // Even an unchanged destination must require a fresh explicit bind for partial speech.
      if (partial) guard.requireExplicitInsert();
      if (cleaned.text().isEmpty()) {
        VoiceAccessibilityService.offerCopy(false);
        set("Ready", "You took back that dictation, so nothing was inserted. "
            + "Insert original in HumType still has it.");
        return;
      }
      boolean requested =
          !partial && VoiceAccessibilityService.deliver(generation, cleaned.text());
      VoiceAccessibilityService.offerCopy(!requested);
      set("Ready",
          (requested
              ? "Inserted. Nothing was sent."
              : (partial ? "Microphone interrupted. Partial transcript ready."
                         : "Transcript ready. " + VoiceAccessibilityService.problem())
                  + " Tap a text field, then Insert or Copy.")
              + (cleaned.cleaned() ? "" : " Cleanup could not run, so this is your original wording."));
    } catch (IOException e) {
      set("Recovery available",
          "Result could not be finalized. Saved audio is available for Retry or Discard.");
    }
  }
  static void reportInterrupted(Context c) {
    if (worthKeeping(c)) {
      set("Recovery available", "Dictation was interrupted. The recording is saved, and the mic still works.");
      VoiceAccessibilityService.say("Interrupted, saved");
    } else {
      set("Ready", "Dictation was interrupted before any words.");
      VoiceAccessibilityService.say("Interrupted");
    }
  }
  static void saveResult(Context c, String text) throws IOException {
    saveResult(c, text, text);
  }
  private static void saveResult(Context c, String text, String raw) throws IOException {
    byte[] data;
    try {
      if (text.getBytes(StandardCharsets.UTF_8).length > TextPostProcessor.RESULT_LIMIT
          || raw.getBytes(StandardCharsets.UTF_8).length > TextPostProcessor.RESULT_LIMIT)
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
