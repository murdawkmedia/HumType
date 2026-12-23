package com.murphy.localvoice;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import com.murphy.localvoice.accessibility.VoiceAccessibilityService;
import com.murphy.localvoice.asr.ModelRepository;
import com.murphy.localvoice.core.CleanupLevel;
import com.murphy.localvoice.core.DictionaryDownload;
import com.murphy.localvoice.core.AppStyleMode;
import com.murphy.localvoice.core.PersonalDictionary;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.*;

/** Explicit setup and private recovery. No audio starts when this activity opens. */
public final class MainActivity extends Activity {
  private TextView status, result, rawResult, setup, shared;
  private RadioGroup cleanup;
  private Spinner style;
  private CheckBox backtrack;
  private CheckBox punctuation;
  private Button insertOriginal, dictionary;
  private Button start, download, retry, discard, insert;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private static final ExecutorService SETUP = Executors.newSingleThreadExecutor();
  private static volatile boolean provisioning;
  private final Runnable refresh = new Runnable() {
    public void run() {
      update();
      handler.postDelayed(this, 500);
    }
  };
  @Override
  public void onCreate(Bundle saved) {
    super.onCreate(saved);
    ScrollView scroll = new ScrollView(this);
    LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    int p = dp(24);
    body.setPadding(p, dp(36), p, p);
    scroll.addView(body);
    setContentView(scroll);
    scroll.setOnApplyWindowInsetsListener((v, insets) -> {
      android.graphics.Insets x = insets.getInsets(WindowInsets.Type.systemBars());
      v.setPadding(x.left, x.top, x.right, x.bottom);
      return insets;
    });
    label(body, "LOCAL VOICE", 14, 0xff8eddbb);
    label(body, "Your words.\nOn your phone.", 34, Color.WHITE);
    label(body,
        "Keep your keyboard. Tap the floating mic to start and stop, or hold it while speaking. "
            + "Text is inserted, never sent.",
        17, 0xffc4d4ce);
    status = label(body, "Ready", 19, 0xff8eddbb);
    setup = label(body, "", 15, 0xffc4d4ce);
    button(body, "1  Allow microphone",
        ()
            -> requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO,
                                      Manifest.permission.POST_NOTIFICATIONS},
                1));
    button(body, "2  Allow floating button",
        ()
            -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));
    button(body, "3  Enable accessibility",
        ()
            -> new AlertDialog.Builder(this)
                .setTitle("Allow editor access")
                .setMessage("Local Voice checks the focused text field so it can insert at the "
                    + "cursor. It does not send messages or upload speech. Android asks "
                    + "you to enable Local Voice under Accessibility. For a personal APK, "
                    + "App info may first require ‘Allow restricted settings’.")
                .setPositiveButton("Open settings",
                    (d, w) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .setNegativeButton("Cancel", null)
                .show());
    download = button(body, "4  Download offline model · 640 MiB",
        ()
            -> new AlertDialog.Builder(this)
                .setTitle("Download Parakeet v3?")
                .setMessage("Downloads a separate, verified model from its pinned public "
                    + "repository. Other apps and their models stay untouched. After "
                    + "setup, dictation works in airplane mode.")
                .setPositiveButton("Download", (d, w) -> downloadModel())
                .setNegativeButton("Cancel", null)
                .show());
    start = button(body, "Start dictation", () -> {
      if (VoiceController.isRecording())
        VoiceController.stop(this);
      else if (!VoiceController.busy()) {
        VoiceController.arm(null);
        VoiceController.start(this, null);
      }
    });
    button(body, "Cancel current dictation", () -> VoiceController.cancel(this));
    label(body, "Dictation style", 21, Color.WHITE);
    style = selector(body, new String[]{"Auto", "Formal", "Casual", "Raw"},
        VoiceController.styleMode(this).ordinal(),
        index -> VoiceController.setStyleMode(this, AppStyleMode.values()[index]));
    label(body, "Auto uses casual punctuation in chats and formal punctuation elsewhere. "
        + "Raw and code apps apply only your dictionary.", 14, 0xffa4b9af);
    label(body, "English cleanup", 21, Color.WHITE);
    cleanup = new RadioGroup(this);
    cleanup.setOrientation(LinearLayout.HORIZONTAL);
    for (CleanupLevel level : CleanupLevel.values()) {
      RadioButton choice = new RadioButton(this);
      choice.setId(View.generateViewId());
      choice.setText(level == CleanupLevel.LIGHT ? "Light" : "Off");
      choice.setMinWidth(dp(96));
      choice.setMinHeight(dp(48));
      cleanup.addView(choice);
      choice.setChecked(VoiceController.cleanupLevel(this) == level);
      choice.setOnClickListener(v -> VoiceController.setCleanupLevel(this, level));
    }
    body.addView(cleanup);
    label(body, "Light removes hesitations and formats amounts, dates and lists. "
        + "Email addresses, “new line” and dictionary entries work at both levels.", 14, 0xffa4b9af);
    backtrack = new CheckBox(this);
    backtrack.setText("Undo spoken corrections");
    backtrack.setChecked(VoiceController.backtrackEnabled(this));
    backtrack.setOnCheckedChangeListener((button, enabled) -> VoiceController.setBacktrackEnabled(this, enabled));
    body.addView(backtrack);
    label(body, "Say “meet Tuesday, actually, Wednesday” to keep “meet Wednesday”.", 14, 0xffa4b9af);
    punctuation = new CheckBox(this);
    punctuation.setText("Spoken punctuation");
    punctuation.setChecked(VoiceController.punctuationEnabled(this));
    punctuation.setOnCheckedChangeListener((button, enabled) -> VoiceController.setPunctuationEnabled(this, enabled));
    body.addView(punctuation);
    label(body, "Turns words like “comma” and “period” into marks. The model already adds "
        + "punctuation, so leave this off to say “trial period”.", 14, 0xffa4b9af);
    dictionary = button(body, "Personal dictionary", this::showDictionary);
    button(body, "Shared dictionary", this::showSharedDictionary);
    shared = label(body, "", 14, 0xffa4b9af);
    label(body, "Last transcript", 21, Color.WHITE);
    result = transcript(body, 17, 0xffd9e5df);
    CheckBox showRaw = new CheckBox(this);
    showRaw.setText("Show original recognition");
    body.addView(showRaw);
    rawResult = transcript(body, 16, 0xffa4b9af);
    rawResult.setVisibility(View.GONE);
    showRaw.setOnCheckedChangeListener((button, enabled) -> {
      rawResult.setVisibility(enabled ? View.VISIBLE : View.GONE);
      if (enabled) rawResult.setText(VoiceController.rawResult(this));
    });
    insert = button(body, "Insert into the current field", () -> chooseInsert(false));
    insertOriginal = button(body, "Insert original", () -> chooseInsert(true));
    button(body, "Copy transcript", () -> {
      String text = VoiceController.lastResult(this);
      if (VoiceController.copy(this, text)) {
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
      }
    });
    retry = button(body, "Retry saved recording", () -> VoiceController.retry(this));
    discard = button(body, "Discard saved recording",
        ()
            -> new AlertDialog.Builder(this)
                .setTitle("Discard saved audio?")
                .setMessage("This removes the failed recording from this phone. Your last "
                    + "transcript stays available.")
                .setPositiveButton("Discard", (d, w) -> VoiceController.discard(this))
                .setNegativeButton("Keep", null)
                .show());
    SharedPreferences bubble = getSharedPreferences("bubble", MODE_PRIVATE);
    label(body, "Floating button size", 18, Color.WHITE);
    selector(body, new String[]{"Compact", "Normal", "Large"},
        (bubble.getInt("size", 100) - 85) / 15,
        index -> bubble.edit().putInt("size", 85 + index * 15).apply());
    label(body, "Floating button opacity", 18, Color.WHITE);
    selector(body, new String[]{"60%", "80%", "100%"},
        (bubble.getInt("opacity", 100) - 60) / 20,
        index -> bubble.edit().putInt("opacity", 60 + index * 20).apply());
    label(body, "Offline by design", 21, Color.WHITE);
    label(body,
        "Recognition uses Parakeet TDT 0.6B v3 by NVIDIA (CC BY 4.0), with Sherpa-ONNX (Apache "
            + "2.0). No account, cloud fallback, meetings or telemetry. The microphone closes before "
            + "transcription.\n\nFirst transcription takes longer while the model loads. A failed or "
            + "interrupted recording stays on this phone until Retry or Discard. Accessibility "
            + "compatibility and speed can vary by device.",
        14, 0xffa4b9af);
  }
  @Override
  public void onResume() {
    super.onResume();
    SharedDictionary.refresh(this, 10_000);
    handler.post(refresh);
  }
  @Override
  public void onPause() {
    handler.removeCallbacks(refresh);
    super.onPause();
  }
  private void update() {
    boolean model = new ModelRepository(this).isReady();
    status.setText(VoiceController.status() + "\n" + VoiceController.message());
    setup.setText("Microphone: "
        + (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED
                ? "allowed"
                : "needed")
        + " · Floating button: " + (Settings.canDrawOverlays(this) ? "allowed" : "needed")
        + "\nAccessibility: " + (VoiceAccessibilityService.connected() ? "enabled" : "needed")
        + " · Model: " + (model ? "verified files ready" : "download needed"));
    start.setText(VoiceController.isRecording() ? "Stop & transcribe" : "Start dictation");
    start.setEnabled(
        model && (!VoiceController.busy() || VoiceController.isRecording()) && !provisioning);
    download.setEnabled(!provisioning && !VoiceController.busy());
    result.setText(VoiceController.lastResult(this));
    for (int i = 0; i < cleanup.getChildCount(); i++)
      cleanup.getChildAt(i).setEnabled(!VoiceController.busy());
    style.setEnabled(!VoiceController.busy());
    backtrack.setEnabled(!VoiceController.busy());
    punctuation.setEnabled(!VoiceController.busy());
    dictionary.setEnabled(!VoiceController.busy());
    shared.setText(SharedDictionary.status(this));
    if (rawResult.getVisibility() == View.VISIBLE) rawResult.setText(VoiceController.rawResult(this));
    boolean recovery = VoiceController.audio(this).exists();
    retry.setEnabled(recovery && !VoiceController.busy());
    discard.setEnabled(recovery && !VoiceController.busy());
    insert.setEnabled(!VoiceController.busy() && result.length() > 0);
    insertOriginal.setEnabled(!VoiceController.busy() && VoiceController.result(this).exists());
  }
  private void chooseInsert(boolean original) {
    if (VoiceController.busy()) return;
    String text = original ? VoiceController.rawResult(this) : VoiceController.lastResult(this);
    if (text.isBlank()) return;
    VoiceAccessibilityService.selectOriginal(original);
    String action = original ? "Insert original" : "Insert";
    String message = "Return to the text field and tap “" + action + "” on the floating button.";
    VoiceController.set("Ready", message);
    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
  }

  private void showDictionary() {
    PersonalDictionary current = VoiceController.dictionary(this);
    Map<String,String> entries = new LinkedHashMap<>(current.entries());
    Map<String,String> snippets = new LinkedHashMap<>(current.snippets());
    java.util.List<String> keys = new java.util.ArrayList<>(entries.keySet());
    keys.addAll(snippets.keySet());
    String[] labels = new String[keys.size()];
    for (int i = 0; i < labels.length; i++)
      labels[i] = keys.get(i) + " → "
          + (i < entries.size() ? entries : snippets).get(keys.get(i));
    int replacements = entries.size();
    new AlertDialog.Builder(this)
        .setTitle("Personal dictionary")
        .setItems(labels, (dialog, index) -> new AlertDialog.Builder(this)
            .setTitle("Remove replacement?")
            .setMessage(labels[index])
            .setPositiveButton("Remove", (d, w) -> {
              (index < replacements ? entries : snippets).remove(keys.get(index));
              VoiceController.setDictionary(this, new PersonalDictionary(entries, snippets));
              showDictionary();
            })
            .setNegativeButton("Cancel", (d, w) -> showDictionary()).show())
        .setPositiveButton("Add phrase", (d, w) -> editDictionary(false))
        .setNeutralButton("Import JSON", (d, w) -> editDictionary(true))
        .setNegativeButton("Done", null).show();
  }

  private void showSharedDictionary() {
    LinearLayout fields = new LinearLayout(this);
    fields.setOrientation(LinearLayout.VERTICAL);
    fields.setPadding(dp(20), dp(8), dp(20), 0);
    EditText link = new EditText(this);
    link.setHint("https://…");
    link.setSingleLine(true);
    link.setInputType(android.text.InputType.TYPE_CLASS_TEXT
        | android.text.InputType.TYPE_TEXT_VARIATION_URI);
    link.setText(SharedDictionary.link(this));
    fields.addView(link, new LinearLayout.LayoutParams(-1, -2));
    EditText password = new EditText(this);
    password.setHint("Password");
    password.setSingleLine(true);
    password.setInputType(android.text.InputType.TYPE_CLASS_TEXT
        | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    password.setText(SharedDictionary.password(this));
    fields.addView(password, new LinearLayout.LayoutParams(-1, -2));
    AlertDialog dialog = new AlertDialog.Builder(this)
        .setTitle("Shared dictionary")
        .setMessage("Paste the private link to your computer's dictionary file and enter its password. The app checks it "
            + "when you open it and while you dictate. It only downloads, and keeps the last copy "
            + "when offline. Your own entries on this phone win.")
        .setView(fields)
        .setPositiveButton("Save", null)
        .setNeutralButton("Turn off", (d, w) -> SharedDictionary.setLink(this, "", ""))
        .setNegativeButton("Cancel", null).show();
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      String value = link.getText().toString().strip();
      if (!DictionaryDownload.isValid(value)) {
        link.setError("Paste the whole link, starting with https://");
        return;
      }
      SharedDictionary.setLink(this, value, password.getText().toString().strip());
      dialog.dismiss();
    });
  }

  private void editDictionary(boolean importing) {
    LinearLayout fields = new LinearLayout(this);
    fields.setOrientation(LinearLayout.VERTICAL);
    fields.setPadding(dp(20), dp(8), dp(20), 0);
    EditText spoken = new EditText(this);
    spoken.setHint(importing ? "Paste JSON" : "Spoken word or phrase");
    spoken.setSingleLine(!importing);
    if (importing) spoken.setMaxLines(6);
    fields.addView(spoken);
    EditText written = new EditText(this);
    written.setHint("Write as");
    if (!importing) fields.addView(written);
    AlertDialog dialog = new AlertDialog.Builder(this)
        .setTitle(importing ? "Import replacements" : "Add replacement")
        .setMessage(importing ? "Merge pairs like [{\"spoken\":\"local voice\",\"written\":\"Local Voice\"}] "
            + "or the Linux dictionary file. Matching entries will be updated." : "Matching phrases ignore case.")
        .setView(fields)
        .setPositiveButton(importing ? "Import" : "Save", null)
        .setNegativeButton("Cancel", null).show();
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      if (VoiceController.busy()) return;
      try {
        String input = spoken.getText().toString().strip();
        PersonalDictionary incoming = importing ? PersonalDictionary.fromJson(input)
            : new PersonalDictionary(Map.of(input, written.getText().toString().strip()));
        if (incoming.entries().isEmpty() && incoming.snippets().isEmpty()
            || !importing && incoming.entries().get(input).isEmpty())
          throw new IllegalArgumentException("Enter a phrase and replacement");
        VoiceController.setDictionary(this, incoming.over(VoiceController.dictionary(this)));
        dialog.dismiss();
        showDictionary();
      } catch (IllegalArgumentException invalid) {
        spoken.setError(importing ? "Check the JSON and replacement pairs." : "Enter both phrases.");
      }
    });
  }

  private void downloadModel() {
    if (provisioning || !VoiceController.beginSetup())
      return;
    provisioning = true;
    VoiceController.set(
        "Downloading model", "Keep Local Voice open during the one-time model download.");
    SETUP.execute(() -> {
      try {
        new ModelRepository(this).download(
            (done, total)
                -> VoiceController.set("Downloading model",
                    (done * 100 / Math.max(1, total)) + "% · verifying each file"));
        VoiceController.set(
            "Ready", "Offline model verified. Tap a text field to show the floating mic.");
      } catch (Exception e) {
        VoiceController.set(
            "Download failed", "No model activated. Check your connection and retry setup.");
      } finally {
        provisioning = false;
        VoiceController.endSetup();
      }
    });
  }
  private Spinner selector(LinearLayout body, String[] choices, int selected,
      java.util.function.IntConsumer save) {
    Spinner spinner = new Spinner(this);
    spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, choices));
    spinner.setSelection(selected);
    spinner.setMinimumHeight(dp(48));
    spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
      public void onItemSelected(AdapterView<?> parent, View v, int index, long id) {
        save.accept(index);
      }
      public void onNothingSelected(AdapterView<?> parent) {}
    });
    body.addView(spinner);
    return spinner;
  }
  private TextView transcript(LinearLayout body, int size, int color) {
    // The selection toolbar must use the same sensitive clip as the Copy buttons.
    TextView text = new TextView(this) {
      @Override public boolean onTextContextMenuItem(int id) {
        if (id != android.R.id.copy) return super.onTextContextMenuItem(id);
        int a = getSelectionStart(), b = getSelectionEnd();
        return a >= 0 && b >= 0 && VoiceController.copy(MainActivity.this,
            getText().subSequence(Math.min(a, b), Math.max(a, b)).toString());
      }
    };
    text.setTextSize(size);
    text.setTextColor(color);
    text.setTextIsSelectable(true);
    text.setPadding(0, dp(10), 0, dp(10));
    body.addView(text);
    return text;
  }
  private TextView label(LinearLayout b, String text, int size, int color) {
    TextView t = new TextView(this);
    t.setText(text);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setPadding(0, dp(10), 0, dp(10));
    b.addView(t);
    return t;
  }
  private Button button(LinearLayout b, String text, Runnable action) {
    Button x = new Button(this);
    x.setText(text);
    x.setAllCaps(false);
    x.setMinHeight(dp(54));
    x.setOnClickListener(v -> action.run());
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(8);
    b.addView(x, p);
    return x;
  }
  private int dp(int v) {
    return Math.round(v * getResources().getDisplayMetrics().density);
  }
}
