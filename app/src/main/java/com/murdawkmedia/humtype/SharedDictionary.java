package com.murdawkmedia.humtype;

import android.content.*;
import android.text.format.DateUtils;
import android.util.AtomicFile;
import com.murdawkmedia.humtype.core.DictionaryDownload;
import com.murdawkmedia.humtype.core.PersonalDictionary;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** Keeps the last good copy of the dictionary behind the user's private link. Download only. */
final class SharedDictionary {
  private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
  private SharedDictionary() {}

  private static SharedPreferences preferences(Context c) {
    return c.getSharedPreferences("sharedDictionary", Context.MODE_PRIVATE);
  }
  private static AtomicFile file(Context c) {
    return new AtomicFile(new File(c.getNoBackupFilesDir(), "shared-dictionary.json"));
  }
  static String link(Context c) {
    return preferences(c).getString("link", "");
  }

  static String password(Context c) {
    return preferences(c).getString("password", "");
  }

  /** An empty link turns sharing off and removes the copy. */
  static synchronized void setLink(Context c, String link, String password) {
    if (!link.equals(link(c)))
      file(c).delete();
    preferences(c).edit().clear().putString("link", link)
        .putString("password", password).apply();
    refresh(c, 0);
  }

  /** Never waits. A failed check keeps the copy already here. */
  static synchronized void refresh(Context context, long minimumAgeMs) {
    Context c = context.getApplicationContext();
    String link = link(c), password = password(c);
    long now = System.currentTimeMillis(), age = now - preferences(c).getLong("checked", 0);
    if (link.isEmpty() || (age >= 0 && age < minimumAgeMs))
      return;
    preferences(c).edit().putLong("checked", now).apply();
    WORKER.execute(() -> {
      try {
        finish(c, link, DictionaryDownload.fetch(link, password), null);
      } catch (IOException | RuntimeException failure) {
        String reason = failure instanceof IOException ? failure.getMessage() : null;
        finish(c, link, null, reason == null ? "Update failed" : reason);
      }
    });
  }

  static synchronized void finish(Context c, String link, String json, String error) {
    if (!link.equals(link(c)))
      return; // Changed or turned off meanwhile.
    SharedPreferences.Editor edit = preferences(c).edit();
    if (json != null) {
      try {
        save(c, json);
        PersonalDictionary d = PersonalDictionary.fromJson(json);
        edit.putLong("updated", System.currentTimeMillis())
            .putInt("entries", d.entries().size() + d.snippets().size());
      } catch (IOException full) {
        error = "Could not save the update";
      }
    }
    edit.putString("error", error).apply();
  }
  private static void save(Context c, String json) throws IOException {
    AtomicFile file = file(c);
    FileOutputStream out = file.startWrite();
    try {
      out.write(json.getBytes(StandardCharsets.UTF_8));
      file.finishWrite(out);
    } catch (IOException failure) {
      file.failWrite(out);
      throw failure;
    }
  }

  static synchronized PersonalDictionary load(Context c) {
    if (link(c).isEmpty())
      return PersonalDictionary.EMPTY;
    try {
      return PersonalDictionary.fromJson(
          new String(file(c).readFully(), StandardCharsets.UTF_8));
    } catch (IOException | IllegalArgumentException none) {
      return PersonalDictionary.EMPTY;
    }
  }

  static String status(Context c) {
    if (link(c).isEmpty())
      return "Not connected. Add a private link to share your computer's dictionary.";
    SharedPreferences p = preferences(c);
    long updated = p.getLong("updated", 0);
    String error = p.getString("error", null);
    String have = updated == 0 ? "Waiting for the first download."
        : p.getInt("entries", 0) + " shared entries, checked "
            + DateUtils.getRelativeTimeSpanString(updated, System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS) + ".";
    return error == null ? have : have + " Last check failed: " + error + ".";
  }
}
