package com.murdawkmedia.humtype;

import android.content.*;
import android.os.Build;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.*;

/**
 * Optional record of what the app did, for finding out why something failed. Off by default.
 * Callers pass fixed descriptions, app names and numbers only: never dictated text, the contents
 * of a field, dictionary entries, links or passwords. It stays in private storage until the user
 * copies or shares it.
 */
public final class ProblemLog {
  static final int LIMIT = 64 * 1024;
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS");
  private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
  private static volatile Context app;
  private static volatile boolean enabled;
  private ProblemLog() {}

  static void init(Context context) {
    app = context;
    enabled = preferences(context).getBoolean("log", false);
    add("App started, " + about(context));
  }
  private static SharedPreferences preferences(Context c) {
    return c.getSharedPreferences("diagnostics", Context.MODE_PRIVATE);
  }
  private static File file(Context c) {
    return new File(c.getNoBackupFilesDir(), "problem-log.txt");
  }
  private static String about(Context c) {
    String version = "?";
    try {
      version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
    } catch (android.content.pm.PackageManager.NameNotFoundException impossible) {
    }
    return "HumType " + version + ", Android " + Build.VERSION.RELEASE + ", "
        + Build.MANUFACTURER + " " + Build.MODEL;
  }
  static boolean enabled() {
    return enabled;
  }
  /** Turning it off keeps what is there until the user clears it. */
  static void setEnabled(Context c, boolean on) {
    if (on == enabled) return;
    if (!on) add("Log turned off");
    enabled = on;
    preferences(c).edit().putBoolean("log", on).apply();
    if (on) add("Log turned on, " + about(c));
  }
  /** Never waits and never fails the caller. */
  public static void add(String event) {
    Context c = app;
    if (!enabled || c == null) return;
    String line = LocalDateTime.now().format(TIME) + "  " + event.replace('\n', ' ') + "\n";
    WRITER.execute(() -> {
      try {
        File f = file(c);
        if (f.length() > LIMIT) trim(f);
        Files.write(f.toPath(), line.getBytes(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      } catch (IOException | RuntimeException full) {
        // The log must never get in the way of dictation.
      }
    });
  }
  /** Keep the newest half, from a whole line. */
  private static void trim(File f) throws IOException {
    String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    int cut = text.indexOf('\n', text.length() / 2) + 1;
    Files.write(f.toPath(), text.substring(cut).getBytes(StandardCharsets.UTF_8));
  }
  /** Waits for pending lines, at most a moment. */
  static String read(Context c) {
    try {
      return WRITER.submit(() -> {
        File f = file(c);
        return f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
      }).get(2, TimeUnit.SECONDS);
    } catch (InterruptedException | ExecutionException | TimeoutException unavailable) {
      return "";
    }
  }
  static void clear(Context c) {
    WRITER.execute(() -> file(c).delete());
  }
}
