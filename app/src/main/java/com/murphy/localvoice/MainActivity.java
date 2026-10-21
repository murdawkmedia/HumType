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
import java.util.concurrent.*;

/** Explicit setup and private recovery. No audio starts when this activity opens. */
public final class MainActivity extends Activity {
  private TextView status, result, rawResult, setup;
  private CheckBox cleanup;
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
    cleanup = new CheckBox(this);
    cleanup.setText("Light English filler cleanup (um, uh and clear hesitation ahs)");
    cleanup.setChecked(VoiceController.cleanupEnabled(this));
    cleanup.setOnCheckedChangeListener((button, enabled) -> VoiceController.setCleanupEnabled(this, enabled));
    body.addView(cleanup);
    label(body, "Turn off for verbatim dictation or other languages. Original recognition is kept below.", 14, 0xffa4b9af);
    label(body, "Last transcript", 21, Color.WHITE);
    result = label(body, "", 17, 0xffd9e5df);
    result.setTextIsSelectable(true);
    CheckBox showRaw = new CheckBox(this);
    showRaw.setText("Show original recognition");
    body.addView(showRaw);
    rawResult = label(body, "", 16, 0xffa4b9af);
    rawResult.setTextIsSelectable(true);
    rawResult.setVisibility(View.GONE);
    showRaw.setOnCheckedChangeListener((button, enabled) -> {
      rawResult.setVisibility(enabled ? View.VISIBLE : View.GONE);
      if (enabled) rawResult.setText(VoiceController.rawResult(this));
    });
    insert = button(body, "Insert into the current field", () -> {
      if (VoiceController.busy())
        return;
      String text = VoiceController.lastResult(this);
      boolean requested = VoiceAccessibilityService.insertExplicit(text);
      VoiceController.set("Ready",
          requested ? "Insert requested. Nothing was sent."
                    : "Focus a supported text field, then use the floating button’s result action "
                  + "or Copy.");
    });
    button(body, "Copy transcript", () -> {
      String text = VoiceController.lastResult(this);
      if (!text.isEmpty()) {
        getSystemService(ClipboardManager.class)
            .setPrimaryClip(ClipData.newPlainText("Local Voice", text));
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
    cleanup.setEnabled(!VoiceController.busy());
    if (rawResult.getVisibility() == View.VISIBLE) rawResult.setText(VoiceController.rawResult(this));
    boolean recovery = VoiceController.audio(this).exists();
    retry.setEnabled(recovery && !VoiceController.busy());
    discard.setEnabled(recovery && !VoiceController.busy());
    insert.setEnabled(false);
    insert.setText("To insert: return to your text field and use the floating result button");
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
