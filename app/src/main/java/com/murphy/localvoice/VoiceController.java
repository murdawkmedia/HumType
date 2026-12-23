package com.murphy.localvoice;

import android.content.*;
import android.os.*;
import com.murphy.localvoice.accessibility.VoiceAccessibilityService;
import com.murphy.localvoice.core.DestinationGuard;
import com.murphy.localvoice.core.AppCategory;
import com.murphy.localvoice.core.AppStyleApplier;
import com.murphy.localvoice.core.AppStyleMode;
import com.murphy.localvoice.core.CleanupLevel;
import com.murphy.localvoice.core.PersonalDictionary;
import com.murphy.localvoice.core.TextPostProcessor;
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
    ClipData clip = ClipData.newPlainText("Local Voice", text);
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
    SharedDictionary.refresh(context, 15 * 60_000);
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
      saveResult(context, cleaned.text(), result);
      VoiceAccessibilityService.selectOriginal(false);
      if (!wav.delete())
        throw new IOException("AUDIO_REMOVE_FAILED");
      // Even an unchanged destination must require a fresh explicit bind for partial speech.
      if (partial) guard.requireExplicitInsert();
      if (cleaned.text().isEmpty()) {
        VoiceAccessibilityService.offerCopy(false);
        set("Ready", "You took back that dictation, so nothing was inserted. "
            + "Insert original in Local Voice still has it.");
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
