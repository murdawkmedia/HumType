package com.murdawkmedia.humtype;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService;
import com.murdawkmedia.humtype.asr.ModelRepository;
import com.murdawkmedia.humtype.core.CleanupLevel;
import com.murdawkmedia.humtype.core.DictionaryDownload;
import com.murdawkmedia.humtype.core.AppStyleMode;
import com.murdawkmedia.humtype.core.PersonalDictionary;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.*;

/** Explicit setup and private recovery. No audio starts when this activity opens. */
public final class MainActivity extends Activity {
  private static final int[] SIZES = {85, 100, 115, 160}, QUIET = {0, 3, 6};
  private Look look;
  private ScrollView home, settings;
  private LinearLayout homeBody, settingsBody, sheet, setupCard, savedCard, tools;
  private View setupTitle, savedTitle, stage;
  private MicView mic;
  private WaveView wave;
  private TextView status, message, saved, result, when;
  private TextView[] microphone, overlay, access, model, personal, shared;
  private Button cancel, retry, copy, insert, version;
  private RadioGroup style;
  private Switch cleanup, backtrack, punctuation;
  private boolean original, setupOnHome;
  private int glowing = -1;
  private long resultStamp = -1;
  private String cleanText = "", rawText = "";
  private android.window.OnBackInvokedCallback back;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private static final ExecutorService SETUP = Executors.newSingleThreadExecutor();
  private static volatile boolean provisioning;
  private final Runnable refresh = new Runnable() {
    public void run() {
      update();
      handler.postDelayed(this, 250);
    }
  };
  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    look = new Look(this);
    FrameLayout root = new FrameLayout(this);
    root.setBackgroundColor(Look.GROUND);
    home = new ScrollView(this);
    settings = new ScrollView(this);
    homeBody = page(root, home);
    settingsBody = page(root, settings);
    setContentView(root);
    // Comfortable line length on tablets and in landscape.
    int side = dp(Math.max(0, (getResources().getConfiguration().screenWidthDp - 640) / 2));
    root.setOnApplyWindowInsetsListener((v, insets) -> {
      android.graphics.Insets x = insets.getInsets(
          WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
      home.setPadding(x.left + side, x.top, x.right + side, 0);
      settings.setPadding(x.left + side, x.top, x.right + side, x.bottom);
      sheet.setPadding(dp(24), dp(24), dp(24), dp(24) + x.bottom);
      return insets;
    });
    addStage();
    addSetup();
    addSaved();
    addTranscript();
    addSettings();
    openSettings(state != null && state.getBoolean("settings"));
    update();
  }
  private LinearLayout page(FrameLayout root, ScrollView scroll) {
    scroll.setFillViewport(true);
    scroll.setVerticalScrollBarEnabled(false);
    LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(body);
    root.addView(scroll);
    return body;
  }
  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putBoolean("settings", settings.getVisibility() == View.VISIBLE);
  }
  void openSettings(boolean open) {
    Look.visible(settings, open);
    Look.visible(home, !open);
    if (open) settings.scrollTo(0, 0);
    if (open && back == null) {
      back = () -> openSettings(false);
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
          android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
    } else if (!open && back != null) {
      getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
      back = null;
    }
  }
  private void addStage() {
    LinearLayout top = look.line(homeBody);
    top.setPadding(dp(24), dp(8), dp(12), 0);
    TextView name = look.heading(top, "HumType", 22);
    ((LinearLayout.LayoutParams) name.getLayoutParams()).weight = 1;
    look.icon(top, R.drawable.ic_settings, "Settings", () -> openSettings(true));

    LinearLayout hero = new LinearLayout(this);
    hero.setOrientation(LinearLayout.VERTICAL);
    hero.setGravity(Gravity.CENTER);
    hero.setPadding(0, 0, 0, dp(24));
    homeBody.addView(hero, new LinearLayout.LayoutParams(-1, -2));
    FrameLayout middle = new FrameLayout(this);
    stage = new View(this);
    middle.addView(stage, new FrameLayout.LayoutParams(-1, -1));
    wave = new WaveView(this, 84, false);
    middle.addView(wave, new FrameLayout.LayoutParams(-1, dp(150), Gravity.CENTER));
    mic = new MicView(this, .8f);
    mic.setFocusable(true);
    mic.setOnClickListener(v -> pressMic());
    middle.addView(mic, new FrameLayout.LayoutParams(dp(164), dp(164), Gravity.CENTER));
    hero.addView(middle, new LinearLayout.LayoutParams(-1, dp(320)));
    status = look.heading(hero, "Ready", 30);
    status.setGravity(Gravity.CENTER);
    // Closer to the mic, over the faint end of its light.
    ((LinearLayout.LayoutParams) status.getLayoutParams()).topMargin = -dp(36);
    status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    message = look.text(hero, "", 16, Look.MUTED);
    message.setGravity(Gravity.CENTER_HORIZONTAL);
    message.setMinLines(2);
    message.setPadding(dp(36), dp(6), dp(36), 0);
    LinearLayout line = look.line(hero);
    line.setGravity(Gravity.CENTER);
    cancel = look.button(line, "Cancel", false, () -> VoiceController.cancel(this));
    cancel.setLayoutParams(new LinearLayout.LayoutParams(dp(140), -2));
  }
  private void addSetup() {
    setupCard = look.card(homeBody, "Setup");
    setupTitle = homeBody.getChildAt(homeBody.getChildCount() - 2);
    microphone = look.row(setupCard, "Microphone", this::askForMicrophone);
    overlay = look.row(setupCard, "Floating button", () -> startActivity(new Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
    access = look.row(setupCard, "Accessibility", () -> new AlertDialog.Builder(this)
        .setTitle("Allow editor access")
        .setMessage("HumType checks the focused text field so it can insert at the "
            + "cursor. It does not send messages or upload speech. Android asks "
            + "you to enable HumType under Accessibility. For a personal APK, "
            + "App info may first require ‘Allow restricted settings’.")
        .setPositiveButton("Open settings",
            (d, w) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
        .setNegativeButton("Cancel", null).show());
    model = look.row(setupCard, "Speech model", this::offerModel);
    setupOnHome = true;
  }
  private void askForMicrophone() {
    if (allowed() || !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        && getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
      // Android no longer shows its question, so go where the answer can be changed.
      startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
          Uri.parse("package:" + getPackageName())));
      return;
    }
    getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
    requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS}, 1);
  }
  private boolean allowed() {
    return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
  }
  private void offerModel() {
    if (provisioning || VoiceController.busy()) return;
    boolean ready = new ModelRepository(this).isReady();
    new AlertDialog.Builder(this)
        .setTitle(ready ? "Download the model again?" : "Download Parakeet v3?")
        .setMessage("Downloads a separate, verified model (about 640 MiB) from its pinned public "
            + "repository. Other apps and their models stay untouched. After "
            + "setup, dictation works in airplane mode.")
        .setPositiveButton("Download", (d, w) -> downloadModel())
        .setNegativeButton("Cancel", null).show();
  }
  /** The mic always answers: it records, stops, or opens the step that is missing. */
  private void pressMic() {
    ProblemLog.add("Mic pressed in the app, " + VoiceController.status());
    if (VoiceController.isRecording()) VoiceController.stop(this);
    else if (VoiceController.busy()) return;
    else if (!allowed()) askForMicrophone();
    else if (!new ModelRepository(this).isReady()) offerModel();
    else {
      VoiceController.arm(null);
      VoiceController.start(this, null);
    }
    update();
  }
  private void addSaved() {
    savedCard = look.card(homeBody, "Saved recording");
    savedTitle = homeBody.getChildAt(homeBody.getChildCount() - 2);
    saved = look.text(savedCard, "", 15, Look.CREAM);
    LinearLayout line = look.line(savedCard);
    retry = look.button(line, "Try again", true, () -> VoiceController.retry(this));
    look.button(line, "Discard", false, () -> new AlertDialog.Builder(this)
        .setTitle("Discard saved audio?")
        .setMessage("This removes the newest saved recording from this phone. Your last "
            + "transcript stays available.")
        .setPositiveButton("Discard", (d, w) -> VoiceController.discard(this))
        .setNegativeButton("Keep", null).show());
  }
  private void addTranscript() {
    sheet = new LinearLayout(this);
    sheet.setOrientation(LinearLayout.VERTICAL);
    sheet.setBackground(look.sheet());
    homeBody.addView(sheet, new LinearLayout.LayoutParams(-1, -2, 1));
    LinearLayout top = look.line(sheet);
    top.setMinimumHeight(dp(48));
    TextView title = look.heading(top, "Last dictation", 20);
    title.setPadding(0, 0, dp(10), 0);
    when = look.text(top, "", 14, Look.MUTED);
    ((LinearLayout.LayoutParams) when.getLayoutParams()).weight = 1;
    result = transcript(sheet, 20, Look.CREAM);
    result.setLineSpacing(0, 1.2f);
    tools = look.line(sheet);
    insert = look.button(tools, "Insert", true, () -> chooseInsert(original));
    look.picture(insert, R.drawable.ic_insert, true);
    copy = look.button(tools, "Copy", false, () -> {
      if (VoiceController.copy(this, original ? rawText : cleanText))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    });
    look.picture(copy, R.drawable.ic_copy, false);
    version = look.button(look.line(sheet), "Show original wording", false, () -> {
      original = !original;
      update();
    });
    version.setBackground(null);
  }
  private void addSettings() {
    LinearLayout top = look.line(settingsBody);
    top.setPadding(dp(12), dp(8), dp(24), dp(20));
    look.icon(top, R.drawable.ic_back, "Back", () -> openSettings(false));
    look.heading(top, "Settings", 28).setPadding(dp(8), 0, 0, 0);
    addWriting();
    addDictionary();
    addButtonLook();
    addEasier();
    addLog();
    look.hint(settingsBody, "Everything happens on this phone. No account, cloud or tracking, and the "
        + "microphone closes before transcription starts.\n\nSpeech model: Parakeet TDT 0.6B v3 by "
        + "NVIDIA (CC BY 4.0), run with Sherpa-ONNX (Apache 2.0).").setPadding(dp(36), 0, dp(36), dp(24));
  }
  private void addWriting() {
    LinearLayout card = look.card(settingsBody, "Writing");
    style = look.choice(card, "Dictation style", new String[] {"Auto", "Formal", "Casual", "Raw"},
        VoiceController.styleMode(this).ordinal(),
        index -> VoiceController.setStyleMode(this, AppStyleMode.values()[index]));
    look.hint(card, "Auto is casual in chats and formal elsewhere. Raw and code apps use only "
        + "your dictionary.");
    look.divider(card);
    cleanup = look.toggle(card, "Clean up speech", VoiceController.cleanupEnabled(this),
        on -> VoiceController.setCleanupLevel(this, on ? CleanupLevel.LIGHT : CleanupLevel.NONE));
    look.hint(card, "Drops “um” and formats amounts, dates and lists.");
    look.divider(card);
    backtrack = look.toggle(card, "Undo spoken corrections", VoiceController.backtrackEnabled(this),
        on -> VoiceController.setBacktrackEnabled(this, on));
    look.hint(card, "“Meet Tuesday, actually, Wednesday” becomes “Meet Wednesday”.");
    look.divider(card);
    punctuation = look.toggle(card, "Spoken punctuation", VoiceController.punctuationEnabled(this),
        on -> VoiceController.setPunctuationEnabled(this, on));
    look.hint(card, "Turns “comma” and “period” into marks. The model already punctuates, so "
        + "leave this off to say “trial period”.").setPadding(0, 0, 0, 0);
  }
  private void addDictionary() {
    LinearLayout card = look.card(settingsBody, "Dictionary");
    personal = look.row(card, "On this phone", () -> {
      if (!VoiceController.busy()) showDictionary();
    });
    shared = look.row(card, "Shared with your computer", this::showSharedDictionary);
  }
  private void addButtonLook() {
    SharedPreferences bubble = getSharedPreferences("bubble", MODE_PRIVATE);
    LinearLayout card = look.card(settingsBody, "Floating button");
    look.text(card, "Size", 14, Look.MUTED);
    look.choice(card, "Floating button size", new String[] {"Small", "Normal", "Large", "Largest"},
        java.util.Arrays.binarySearch(SIZES, bubble.getInt("size", 100)),
        index -> bubble.edit().putInt("size", SIZES[index]).apply());
    look.divider(card);
    look.text(card, "Opacity", 14, Look.MUTED);
    look.choice(card, "Floating button opacity", new String[] {"60%", "80%", "100%"},
        (bubble.getInt("opacity", 100) - 60) / 20,
        index -> bubble.edit().putInt("opacity", 60 + index * 20).apply());
  }
  /** For anyone who finds a small button, a second tap or a steady finger hard. */
  private void addEasier() {
    SharedPreferences bubble = getSharedPreferences("bubble", MODE_PRIVATE);
    LinearLayout card = look.card(settingsBody, "Easier to use");
    look.text(card, "Stop when you go quiet", 16, Look.CREAM);
    look.choice(card, "Stop when you go quiet", new String[] {"Off", "3 seconds", "6 seconds"},
        java.util.Arrays.binarySearch(QUIET, VoiceController.stopAfterQuiet(this)),
        index -> VoiceController.setStopAfterQuiet(this, QUIET[index]));
    look.hint(card, "Finishes without a second tap. It waits for your first words, however long "
        + "that takes. In a noisy room you may still need to tap.");
    look.divider(card);
    look.toggle(card, "Ignore shaky taps", bubble.getBoolean("steady", false),
        on -> bubble.edit().putBoolean("steady", on).apply());
    look.hint(card, "A long or slightly sliding press counts as one tap, and an extra tap within a "
        + "second does nothing. Holding to talk is off. To move the button, drag it further.");
    look.divider(card);
    look.row(card, "Start without the button", () -> new AlertDialog.Builder(this)
        .setTitle("Start without the button")
        .setMessage("In Android's Accessibility settings, open “" + getString(R.string.shortcut_name)
            + "” and turn on its shortcut. Android lets you choose how to use it, such as holding "
            + "both volume keys.\n\nThen tap a text field, use the shortcut and talk. Use it again "
            + "to stop.")
        .setPositiveButton("Open settings",
            (d, w) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
        .setNegativeButton("Cancel", null).show())[0]
        .setText("Use the volume keys or another Android shortcut");
  }
  private void addLog() {
    LinearLayout card = look.card(settingsBody, "Something not working?");
    look.toggle(card, "Keep a problem log", ProblemLog.enabled(), on -> ProblemLog.setEnabled(this, on));
    look.hint(card, "Writes down what the app does: times, which app you were in, and "
        + "what the microphone reported. Never your words, audio, dictionary, link or password. "
        + "It stays on this phone unless you share it.");
    look.button(look.line(card), "View log", false, () -> showLog());
  }
  AlertDialog showLog() {
    String log = ProblemLog.read(this);
    ScrollView scroll = new ScrollView(this);
    TextView text = new TextView(this);
    text.setText(log.isEmpty() ? ProblemLog.enabled()
        ? "Nothing yet. Use the mic, then come back." : "Turn the log on, then use the mic." : log);
    text.setTextSize(12);
    text.setTypeface(android.graphics.Typeface.MONOSPACE);
    text.setTextColor(Look.CREAM);
    text.setTextIsSelectable(true);
    text.setPadding(dp(20), dp(12), dp(20), dp(12));
    scroll.addView(text);
    AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Problem log")
        .setView(scroll).setNegativeButton("Close", null);
    if (!log.isEmpty())
      dialog.setPositiveButton("Share", (d, w) -> startActivity(Intent.createChooser(
              new Intent(Intent.ACTION_SEND).setType("text/plain")
                  .putExtra(Intent.EXTRA_SUBJECT, "HumType problem log")
                  .putExtra(Intent.EXTRA_TEXT, log), "Share the log")))
          .setNeutralButton("Clear", (d, w) -> ProblemLog.clear(this));
    AlertDialog shown = dialog.show();
    scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); // The newest lines matter most.
    return shown;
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
    boolean busy = VoiceController.busy();
    boolean hasModel = new ModelRepository(this).isReady(), canShow = Settings.canDrawOverlays(this);
    boolean connected = VoiceAccessibilityService.connected();
    boolean complete = hasModel && canShow && connected && allowed();
    int now = MicView.currentState();
    mic.setState(now);
    wave.setState(now);
    int glow = now == MicView.LISTENING || now == MicView.STARTING ? Look.CORAL : Look.MINT;
    if (glow != glowing) stage.setBackground(look.glow(glow));
    glowing = glow;
    mic.setContentDescription(now == MicView.LISTENING || now == MicView.STARTING ? "Stop and transcribe"
        : busy ? "Working" : "Start dictation");
    String state = VoiceController.status();
    boolean plain = state.equals("Ready") && !busy;
    Look.show(status, plain && !complete ? "Almost ready"
        : state.equals("Recovery available") ? "Recording saved" : state);
    Look.show(message, plain && !complete ? "Finish the steps below, then tap any text field."
        : VoiceController.message());
    // Keeps its place, so nothing jumps when recording starts.
    cancel.setVisibility(VoiceController.sessionActive() ? View.VISIBLE : View.INVISIBLE);
    step(microphone, allowed(), "Records only after you tap");
    step(overlay, canShow, "Shows the mic over your other apps");
    step(access, connected, "Finds the text field and puts the words in");
    step(model, hasModel, "Works offline after one 640 MiB download");
    if (provisioning) Look.show(model[1], "Downloading");
    placeSetup(!complete);
    int waiting = busy ? 0 : VoiceController.savedCount(this);
    Look.visible(savedCard, waiting > 0);
    Look.visible(savedTitle, waiting > 0);
    Look.show(saved, waiting > 1 ? waiting + " dictations did not finish. The newest goes first."
        : "A dictation did not finish. Turn it into text, or remove it.");
    retry.setEnabled(hasModel);
    showTranscript(busy);
    for (int i = 0; i < style.getChildCount(); i++) style.getChildAt(i).setEnabled(!busy);
    for (Switch s : new Switch[] {cleanup, backtrack, punctuation}) s.setEnabled(!busy);
    PersonalDictionary mine = VoiceController.dictionary(this);
    int entries = mine.entries().size() + mine.snippets().size();
    Look.show(personal[0], entries == 0 ? "Teach it names and spellings"
        : entries == 1 ? "1 entry" : entries + " entries");
    Look.show(shared[0], SharedDictionary.status(this));
  }
  private void step(TextView[] row, boolean done, String why) {
    Look.show(row[0], why);
    Look.show(row[1], done ? "On" : "Set up");
    row[1].setTextColor(done ? Look.MUTED : Look.CORAL);
  }
  /** Missing steps come right after the mic. Finished setup lives at the end of Settings. */
  private void placeSetup(boolean onHome) {
    if (onHome == setupOnHome) return;
    setupOnHome = onHome;
    LinearLayout from = onHome ? settingsBody : homeBody, to = onHome ? homeBody : settingsBody;
    from.removeView(setupTitle);
    from.removeView(setupCard);
    int at = onHome ? 2 : to.getChildCount() - 1;
    to.addView(setupTitle, at);
    to.addView(setupCard, at + 1);
  }
  private void showTranscript(boolean busy) {
    java.io.File file = VoiceController.result(this);
    long stamp = file.exists() ? file.lastModified() * 31 + file.length() : 0;
    if (stamp != resultStamp) {
      resultStamp = stamp;
      cleanText = VoiceController.lastResult(this);
      rawText = VoiceController.rawResult(this);
      original = false;
    }
    boolean any = !rawText.isEmpty();
    String chosen = original ? rawText : cleanText;
    Look.visible(tools, any);
    Look.visible(version, any && !rawText.equals(cleanText));
    Look.show(version, original ? "Show cleaned up wording" : "Show original wording");
    long age = System.currentTimeMillis() - file.lastModified();
    Look.show(when, !any ? "" : age < 60_000 ? "Just now" : android.text.format.DateUtils.getRelativeTimeSpanString(file.lastModified(),
        System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString());
    result.setTextColor(any && !chosen.isEmpty() ? Look.CREAM : Look.MUTED);
    Look.show(result, !any ? "What you say shows up here."
        : chosen.isEmpty() ? "You took this one back. The original still has it." : chosen);
    insert.setEnabled(!busy && !chosen.isBlank());
    copy.setEnabled(!chosen.isEmpty());
    insert.setAlpha(insert.isEnabled() ? 1 : .45f);
    copy.setAlpha(copy.isEnabled() ? 1 : .45f);
  }
  private void chooseInsert(boolean original) {
    if (VoiceController.busy()) return;
    String text = original ? VoiceController.rawResult(this) : VoiceController.lastResult(this);
    if (text.isBlank()) return;
    VoiceAccessibilityService.insertInNextField(original);
    String message = "Tap your text field. The words go in by themselves.";
    VoiceController.set("Ready", message);
    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    moveTaskToBack(true);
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
        .setMessage(importing ? "Merge pairs like [{\"spoken\":\"hum type\",\"written\":\"HumType\"}] "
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
        "Downloading model", "Keep HumType open during the one-time model download.");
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
  private int dp(int v) {
    return Math.round(v * getResources().getDisplayMetrics().density);
  }
}
