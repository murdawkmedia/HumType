package com.murdawkmedia.humtype.accessibility;

import android.accessibilityservice.*;
import android.app.KeyguardManager;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.accessibility.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import com.murdawkmedia.humtype.*;
import com.murdawkmedia.humtype.core.*;

/** Tracks only the active editor. Its text is never kept; one check looks for a space at the cursor. */
public final class VoiceAccessibilityService extends AccessibilityService {
  private static volatile java.lang.ref.WeakReference<VoiceAccessibilityService> instance =
      new java.lang.ref.WeakReference<>(null);
  private final Handler handler = new Handler(Looper.getMainLooper());
  private long session;
  private boolean spaceNeeded;
  // Web pages report the page itself as focused, so remember the box inside it.
  private AccessibilityNodeInfo touched;
  private WindowManager windows;
  private LinearLayout bubble;
  private MicView mic;
  private WaveView wave;
  private TextView note, insert, cancel, copy;
  // A few words beside the mic when a tap or a dictation did not work.
  private static String noteText = "";
  private static long noteUntil;
  private String lastSight = "";
  private static boolean copyPending;
  // The last dictation has not reached a field, so the bubble offers it.
  private static boolean undelivered;
  // Set by the Insert buttons in the app: the next text field gets the words.
  private static long insertUntil;
  private static String problem = "";
  private long copyUntil;
  private boolean rightEdge;
  private int sizePercent;
  public static void offerCopy(boolean offer) {
    copyPending = offer;
    undelivered = offer;
    insertUntil = 0;
    VoiceAccessibilityService service = instance.get();
    if (service != null) service.copyUntil = 0;
  }
  /** Main thread. */
  public static void say(String words) {
    noteText = words;
    noteUntil = SystemClock.uptimeMillis() + 4000;
    VoiceAccessibilityService service = instance.get();
    if (service != null) service.refresh();
  }
  public static void recordingFinished() {
    VoiceAccessibilityService service = instance.get();
    if (service != null && service.gestures != null) {
      service.handler.removeCallbacks(service.held);
      service.gestures.onFinished(SystemClock.uptimeMillis());
    }
  }
  private static boolean originalSelected;
  public static void selectOriginal(boolean original) {
    originalSelected = original;
  }
  /** Put the chosen text into the next text field the user opens, once, within a minute. */
  public static void insertInNextField(boolean original) {
    offerCopy(true);
    originalSelected = original;
    insertUntil = SystemClock.uptimeMillis() + 60_000;
  }
  /** Why the last insertion did not happen, in words for the status line. */
  public static String problem() {
    return problem;
  }
  private WindowManager.LayoutParams layout;
  private boolean shown;
  private boolean wasOpen;
  private GestureMachine gestures;
  private boolean steady;
  private float dragSlop;
  private float downX, downY;
  private int startX, startY;
  private boolean dragging;
  private final Runnable tick = new Runnable() {
    public void run() {
      refresh();
      handler.postDelayed(this, 200);
    }
  };
  private final Runnable held = () -> dispatch(gestures.onTime(SystemClock.uptimeMillis()));
  @Override
  public InputMethod onCreateInputMethod() {
    return new TrackingMethod(this);
  }
  private final class TrackingMethod extends InputMethod {
    TrackingMethod(AccessibilityService service) {
      super(service);
    }
    @Override
    public void onStartInput(EditorInfo info, boolean restart) {
      super.onStartInput(info, restart);
      session++;
      refresh();
    }
    @Override
    public void onFinishInput() {
      super.onFinishInput();
      refresh();
    }
  }
  @Override
  protected void onServiceConnected() {
    super.onServiceConnected();
    instance = new java.lang.ref.WeakReference<>(this);
    windows = getSystemService(WindowManager.class);
    ProblemLog.add("Accessibility connected");
    handler.post(tick);
  }
  @Override
  public void onAccessibilityEvent(AccessibilityEvent event) {
    int type = event.getEventType();
    if (type == AccessibilityEvent.TYPE_VIEW_FOCUSED
        || type == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        || type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
      AccessibilityNodeInfo source = event.getSource();
      if (source != null && source.isEditable()) touched = source;
    }
    refresh();
  }
  @Override
  public void onInterrupt() {
    ProblemLog.add("Accessibility interrupted by Android");
    VoiceController.interrupt(this);
    hide();
  }
  @Override
  public void onDestroy() {
    ProblemLog.add("Accessibility disconnected");
    handler.removeCallbacksAndMessages(null);
    if (VoiceController.busy())
      VoiceController.interrupt(this);
    hide();
    instance = new java.lang.ref.WeakReference<>(null);
    super.onDestroy();
  }
  public static boolean connected() {
    return instance.get() != null;
  }
  public static DestinationGuard.Snapshot currentSnapshot() {
    VoiceAccessibilityService s = instance.get();
    return s == null ? null : s.snapshot();
  }
  private DestinationGuard.Snapshot snapshot() {
    InputMethod method = getInputMethod();
    EditorInfo info = method == null ? null : method.getCurrentInputEditorInfo();
    AccessibilityNodeInfo root = getRootInActiveWindow();
    AccessibilityNodeInfo node =
        root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
    if (node != null && !node.isEditable() && touched != null
        && touched.getWindowId() == node.getWindowId() && touched.refresh())
      node = touched;
    if (node == null || !node.isEditable() || !node.isFocused() || !node.isVisibleToUser()
        || info == null || !method.getCurrentInputStarted() || node.getPackageName() == null
        || !node.getPackageName().toString().equals(info.packageName))
      return null;
    boolean secret =
        node.isPassword() || protectedType(info.inputType) || protectedType(node.getInputType())
        || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        || AppStyleClassifier.classify(info.packageName) == AppCategory.SENSITIVE;
    spaceNeeded = !secret && !node.isShowingHintText() && TextPostProcessor.needsSpaceAt(
        node.getText(), Math.min(node.getTextSelectionStart(), node.getTextSelectionEnd()));
    boolean multiLine = (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
        && (info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        && (info.imeOptions & EditorInfo.IME_MASK_ACTION) != EditorInfo.IME_ACTION_SEND;
    return new DestinationGuard.Snapshot(info.packageName, node.getWindowId(),
        "field-" + node.hashCode(), session, secret, multiLine);
  }
  /**
   * Android's own shortcut, such as holding both volume keys, starts and stops without the button.
   * It takes the focus for a moment, so wait for the text field to have it again.
   */
  public static void toggle(Context context) {
    ProblemLog.add("Shortcut used, " + VoiceController.status());
    VoiceAccessibilityService s = instance.get();
    if (VoiceController.isRecording()) VoiceController.stop(context);
    else if (s == null) tell(context, "Finish Setup in HumType first");
    else if (VoiceController.busy()) tell(context, "HumType is still working on your last words");
    else s.startInField(SystemClock.uptimeMillis() + 2000);
  }
  private void startInField(long until) {
    if (VoiceController.busy() || getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
    DestinationGuard.Snapshot target = snapshot();
    if (DestinationGuard.eligible(target)) {
      VoiceController.arm(target);
      VoiceController.start(this, target);
    } else if (SystemClock.uptimeMillis() < until) {
      handler.postDelayed(() -> startInField(until), 100);
    } else {
      tell(this, target == null ? "Tap a text field first" : "HumType does not work in this field");
    }
  }
  /** The button may be hidden here. A screen reader speaks these. */
  private static void tell(Context context, String words) {
    Toast.makeText(context, words, Toast.LENGTH_LONG).show();
  }
  private static boolean protectedType(int type) {
    int cls = type & InputType.TYPE_MASK_CLASS;
    int variation = type & InputType.TYPE_MASK_VARIATION;
    return (cls == InputType.TYPE_CLASS_TEXT
               && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                   || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                   || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        || cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE;
  }
  /** True means a single asynchronous insert request was issued, never confirmed success. */
  public static boolean deliver(long generation, String text) {
    VoiceAccessibilityService s = instance.get();
    problem = "Accessibility is off.";
    try {
      return s != null && s.requestInsert(generation, text);
    } catch (RuntimeException disconnected) {
      // The editor or service can disappear while the final snapshot is taken.
      problem = "The text field closed.";
      return false;
    }
  }
  private boolean requestInsert(long generation, String text) {
    if (text == null || text.isEmpty())
      return false;
    DestinationGuard.Snapshot current = snapshot();
    InputMethod method = getInputMethod();
    InputMethod.AccessibilityInputConnection connection =
        method == null ? null : method.getCurrentInputConnection();
    if (current == null || connection == null) {
      problem = "No text field was active.";
      return false;
    }
    if (!VoiceController.guard.claimCommit(generation, current)) {
      problem = current.protectedField ? "This field is protected."
          : VoiceController.guard.target() == null ? "Dictation did not start in a text field."
                                                   : "You moved to another text field.";
      return false;
    }
    ProblemLog.add("Inserting into " + current.packageName);
    String words = TextPostProcessor.forDestination(text, current.multiLine);
    try {
      // Android finishes the keyboard's half-typed word first, so nothing is replaced.
      connection.commitText(spaceNeeded ? TextPostProcessor.withLeadingSpace(words) : words, 1, null);
      return true;
    } catch (RuntimeException e) {
      problem = "The text field closed.";
      return false;
    }
  }
  /** The user asked for the text in whatever field is focused now. */
  public static boolean insertExplicit(String text) {
    VoiceAccessibilityService s = instance.get();
    problem = "No text field was active.";
    if (s == null || text == null || text.isBlank() || VoiceController.busy())
      return false;
    DestinationGuard.Snapshot target = s.snapshot();
    if (!DestinationGuard.eligible(target))
      return false;
    return deliver(VoiceController.arm(target), text);
  }
  private void insertSelected() {
    boolean requested = insertExplicit(selectedText());
    if (requested) selectOriginal(false);
    offerCopy(!requested);
    VoiceController.set("Ready", requested ? "Inserted. Nothing was sent."
        : "Not inserted. " + problem + " Copy is available in HumType.");
  }
  private void refresh() {
    if (windows == null)
      return;
    feel();
    boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
    DestinationGuard.Snapshot target = locked ? null : snapshot();
    if (locked && VoiceController.busy())
      VoiceController.interrupt(this);
    // The shortcut works with the keyboard closed, and still needs Cancel and what went wrong.
    boolean keyboard = VoiceController.sessionActive() || SystemClock.uptimeMillis() < noteUntil;
    for (AccessibilityWindowInfo w : getWindows())
      if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
        keyboard = true;
        break;
      }
    boolean visible = !locked && Settings.canDrawOverlays(this) && target != null
        && !target.protectedField && keyboard;
    // Which condition hides the button, without looking at what is in the field.
    String sight = locked ? "Button hidden: phone locked"
        : target == null ? "Button hidden: no text field"
        : target.protectedField ? "Button hidden: protected field in " + target.packageName
        : !keyboard ? "Button hidden: keyboard closed in " + target.packageName
        : !visible ? "Button hidden: not allowed over other apps"
                   : "Button shown in " + target.packageName;
    if (!sight.equals(lastSight)) ProblemLog.add(sight);
    lastSight = sight;
    if (!visible) {
      hide();
      return;
    }
    if (!shown) show();
    if (!shown) return;
    applyAppearance();
    mic.setState(MicView.currentState());
    wave.setState(MicView.currentState());
    wave.setVisibility(MicView.currentState() == MicView.LISTENING ? View.VISIBLE : View.GONE);
    mic.setContentDescription(MicView.currentState() != MicView.WORKING && VoiceController.isRecording() ? "Stop dictation"
        : VoiceController.busy() ? "Working on your dictation" : steady ? "Tap to dictate" : "Tap or hold to dictate");
    boolean noted = SystemClock.uptimeMillis() < noteUntil && !VoiceController.isRecording();
    if (noted && !note.getText().toString().equals(noteText)) note.setText(noteText);
    note.setVisibility(noted ? View.VISIBLE : View.GONE);
    if (!noted) note.setText("");
    String action = originalSelected ? "Insert original" : "Insert";
    insert.setText(action);
    insert.setContentDescription(action + " here and finish the current keyboard word");
    if (SystemClock.uptimeMillis() < insertUntil && !VoiceController.busy()) insertSelected();
    boolean available = undelivered && !VoiceController.busy() && !selectedText().isEmpty();
    insert.setVisibility(available ? View.VISIBLE : View.GONE);
    cancel.setVisibility(VoiceController.sessionActive() ? View.VISIBLE : View.GONE);
    long now = SystemClock.uptimeMillis();
    if (available && copyPending) {
      copyPending = false;
      copyUntil = now + 5000;
    }
    copy.setVisibility(available && now < copyUntil ? View.VISIBLE : View.GONE);
  }
  /** One short buzz when the microphone opens and two once it has closed, to feel without looking. */
  private void feel() {
    String state = VoiceController.status();
    boolean open = VoiceController.isRecording()
        && (state.equals("Listening") || state.equals("Finishing"));
    if (open == wasOpen) return;
    wasOpen = open;
    Vibrator vibrator = getSystemService(Vibrator.class);
    if (vibrator != null)
      vibrator.vibrate(open ? VibrationEffect.createOneShot(15, VibrationEffect.DEFAULT_AMPLITUDE)
          : VibrationEffect.createWaveform(new long[] {0, 15, 90, 15}, -1));
  }
  private String selectedText() {
    return originalSelected ? VoiceController.rawResult(this) : VoiceController.lastResult(this);
  }
  private void show() {
    if (bubble == null) {
      bubble = new LinearLayout(this);
      bubble.setOrientation(LinearLayout.HORIZONTAL);
      bubble.setPadding(dp(4), dp(4), dp(4), dp(4));
      android.graphics.drawable.GradientDrawable bg =
          new android.graphics.drawable.GradientDrawable();
      bg.setColor(0xf2102019);
      bg.setCornerRadius(dp(40));
      bg.setStroke(dp(1), 0x33ffffff);
      bubble.setBackground(bg);
      bubble.setElevation(dp(6));
      mic = new MicButton();
      mic.setOnClickListener(v -> {
        // Accessibility activation has no pointer events.
        long now = SystemClock.uptimeMillis();
        if (beginGesture(now, 0, 0)) dispatch(gestures.onUp(now, 0, 0));
      });
      bubble.addView(mic);
      wave = new WaveView(this, 0, true);
      bubble.addView(wave);
      note = actionButton("");
      note.setTextColor(0xfff4efe3);
      note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      insert = actionButton("");
      copy = actionButton("Copy");
      cancel = actionButton("×");
      cancel.setContentDescription("Cancel dictation");
      cancel.setOnClickListener(v -> {
        if (VoiceController.sessionActive()) {
          recordingFinished();
          VoiceController.cancel(this);
        }
      });
      copy.setOnClickListener(v -> {
        if (!VoiceController.busy() && VoiceController.copy(this, selectedText())) {
          selectOriginal(false);
          copy.setVisibility(View.GONE);
        }
      });
      insert.setOnClickListener(v -> {
        if (!VoiceController.busy()) insertSelected();
      });
    }
    layout = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, dp(60),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT);
    SharedPreferences prefs = getSharedPreferences("bubble", MODE_PRIVATE);
    steady = prefs.getBoolean("steady", false);
    dragSlop = dp(steady ? 48 : 12);
    gestures = steady ? GestureMachine.steady(dragSlop) : new GestureMachine(350, dragSlop);
    int screen = windows.getCurrentWindowMetrics().getBounds().width();
    rightEdge = prefs.getBoolean("right", prefs.getInt("x", screen) >= screen / 2);
    pinToEdge();
    sizePercent = 0;
    applyAppearance();
    layout.y = getSharedPreferences("bubble", 0).getInt("y", dp(300));
    clamp();
    try {
      windows.addView(bubble, layout);
      shown = true;
    } catch (RuntimeException e) {
      shown = false;
      ProblemLog.add("Button could not be shown: " + e.getClass().getSimpleName());
      VoiceController.set("Setup needed", "Allow the floating button in Android settings.");
    }
  }
  private TextView actionButton(String caption) {
    TextView view = new TextView(this);
    view.setText(caption);
    view.setTextColor(0xff8eddbb);
    view.setGravity(Gravity.CENTER);
    view.setPadding(dp(10), 0, dp(10), 0);
    view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    view.setFocusable(false);
    bubble.addView(view);
    return view;
  }
  private void applyAppearance() {
    SharedPreferences prefs = getSharedPreferences("bubble", MODE_PRIVATE);
    int size = prefs.getInt("size", 100);
    float opacity = prefs.getInt("opacity", 100) / 100f;
    if (sizePercent == size && layout.alpha == opacity) return;
    sizePercent = size;
    layout.alpha = opacity;
    float scale = size / 100f;
    int round = Math.round(dp(52) * scale);
    mic.setLayoutParams(new LinearLayout.LayoutParams(round, round));
    LinearLayout.LayoutParams bars = new LinearLayout.LayoutParams(round, round / 2);
    bars.gravity = Gravity.CENTER_VERTICAL;
    bars.setMargins(dp(8), 0, dp(4), 0);
    wave.setLayoutParams(bars);
    for (TextView view : new TextView[]{note, insert, copy, cancel}) {
      view.setTextSize((view == cancel ? 24 : 14) * scale);
      view.setMinWidth(Math.round(dp(48) * scale));
      view.setMinHeight(Math.round(dp(52) * scale));
    }
    layout.height = Math.round(dp(52) * scale) + dp(8);
    if (shown) windows.updateViewLayout(bubble, layout);
  }
  private boolean beginGesture(long now, float x, float y) {
    if (gestures.tracking()) return refuse("already pressed", null);
    if (MicView.currentState() == MicView.WORKING)
      return refuse("still busy, " + VoiceController.status(), "One moment");
    DestinationGuard.Snapshot target = snapshot();
    if (target == null) return refuse("no text field", "Tap your text field first");
    if (target.protectedField) return refuse("protected field", "Not in this field");
    gestures.onDown(now, x, y, VoiceController.isRecording(), target);
    if (!gestures.tracking()) return refuse("too soon after the last tap", null);
    ProblemLog.add("Mic pressed, " + VoiceController.status());
    if (!VoiceController.busy()) VoiceController.arm(target);
    return true;
  }
  private boolean refuse(String reason, String words) {
    ProblemLog.add("Mic press ignored: " + reason);
    if (words != null) say(words);
    return false;
  }
  private final class MicButton extends MicView {
    private GestureMachine.Event tap;
    MicButton() {
      super(VoiceAccessibilityService.this, .84f);
    }
    @Override public boolean performClick() {
      if (tap == null) return super.performClick();
      dispatch(tap);
      return true;
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
      long now = SystemClock.uptimeMillis();
      float x = event.getRawX(), y = event.getRawY();
      switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        dragging = false;
        if (!beginGesture(now, x, y)) return false;
        setPressed(true);
        downX = x;
        downY = y;
        startX = layout.x;
        startY = layout.y;
        handler.postDelayed(held, 350);
        return true;
      case MotionEvent.ACTION_MOVE:
        if (Math.hypot(x - downX, y - downY) > dragSlop) {
          dragging = true;
          handler.removeCallbacks(held);
        }
        dispatch(gestures.onMove(now, x, y));
        if (dragging) {
          layout.x = startX + (int) (rightEdge ? downX - x : x - downX);
          layout.y = startY + (int) (y - downY);
          clamp();
          if (shown)
            windows.updateViewLayout(bubble, layout);
        }
        return true;
      case MotionEvent.ACTION_UP:
        setPressed(false);
        handler.removeCallbacks(held);
        tap = gestures.onUp(now, x, y);
        if (tap.action != GestureMachine.Action.NONE) performClick();
        tap = null;
        if (dragging) {
          dragging = false;
          int screen = windows.getCurrentWindowMetrics().getBounds().width();
          int left = rightEdge ? screen - bubble.getWidth() - layout.x : layout.x;
          left = BubbleLayoutMath.snapX(left, screen, bubble.getWidth(), dp(4));
          rightEdge = left > dp(4);
          pinToEdge();
          if (shown) windows.updateViewLayout(bubble, layout);
          getSharedPreferences("bubble", 0)
              .edit()
              .putBoolean("right", rightEdge)
              .putInt("x", left)
              .putInt("y", layout.y)
              .apply();
        }
        return true;
      case MotionEvent.ACTION_POINTER_DOWN:
        if (steady) return true; // A second finger that lands by accident.
        // Falls through.
      case MotionEvent.ACTION_CANCEL:
        setPressed(false);
        dragging = false;
        handler.removeCallbacks(held);
        if (gestures.onCancel(now).action == GestureMachine.Action.CANCEL)
          VoiceController.interrupt(VoiceAccessibilityService.this);
        return true;
      default:
        return true;
      }
    }
  }
  private void dispatch(GestureMachine.Event event) {
    if (event.action != GestureMachine.Action.NONE) ProblemLog.add("Mic: " + event.action);
    switch (event.action) {
      case START:
        VoiceController.start(this, event.target);
        break;
      case STOP:
        VoiceController.stop(this);
        break;
      case CANCEL:
        VoiceController.cancel(this);
        break;
      default:
        break;
    }
  }
  private void clamp() {
    android.graphics.Rect bounds = windows.getCurrentWindowMetrics().getBounds();
    int width = bubble.getWidth() > 0 ? bubble.getWidth() : dp(64);
    layout.x = BubbleLayoutMath.clampX(layout.x, bounds.width(), width, dp(4));
    layout.y = Math.max(dp(32), Math.min(layout.y, bounds.height() - layout.height - dp(20)));
  }
  /** Measured from its own edge, so it can grow and shrink without being moved. */
  private void pinToEdge() {
    layout.gravity = Gravity.TOP | (rightEdge ? Gravity.RIGHT : Gravity.LEFT);
    layout.x = dp(4);
    bubble.setLayoutDirection(rightEdge ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
  }
  private void hide() {
    copyUntil = 0;
    dragging = false;
    handler.removeCallbacks(held);
    if (gestures != null && gestures.onCancel(SystemClock.uptimeMillis()).action == GestureMachine.Action.CANCEL)
      VoiceController.interrupt(this);
    if (shown) {
      try {
        windows.removeView(bubble);
      } catch (RuntimeException ignored) {
      }
      shown = false;
    }
  }
  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }
}
