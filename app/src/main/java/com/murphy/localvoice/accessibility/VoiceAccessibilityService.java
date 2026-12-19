package com.murphy.localvoice.accessibility;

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
import com.murphy.localvoice.*;
import com.murphy.localvoice.core.*;

/** Tracks only the active editor. Raw text is immediately hashed and never persisted. */
public final class VoiceAccessibilityService extends AccessibilityService {
  private static volatile java.lang.ref.WeakReference<VoiceAccessibilityService> instance =
      new java.lang.ref.WeakReference<>(null);
  private final Handler handler = new Handler(Looper.getMainLooper());
  private long session, field;
  private boolean compositionKnown, composing;
  private int imeStart = -1, imeEnd = -1;
  private AccessibilityNodeInfo previousNode;
  private WindowManager windows;
  private LinearLayout bubble;
  private TextView mic, insert, cancel, copy;
  private static boolean copyPending;
  private long copyUntil;
  private boolean rightEdge;
  private int sizePercent;
  public static void offerCopy(boolean offer) {
    copyPending = offer;
    VoiceAccessibilityService service = instance.get();
    if (service != null) service.copyUntil = 0;
  }
  public static void recordingFinished() {
    VoiceAccessibilityService service = instance.get();
    if (service != null && service.gestures != null) {
      service.handler.removeCallbacks(service.held);
      service.gestures.onFinished(SystemClock.uptimeMillis());
    }
  }
  // A choice made in the activity still needs a tap on the focused editor's bubble.
  private static boolean originalSelected;
  public static void selectOriginal(boolean original) {
    originalSelected = original;
  }
  private WindowManager.LayoutParams layout;
  private boolean shown;
  private String previousState = "";
  private GestureMachine gestures;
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
      compositionKnown = false;
      composing = true;
      imeStart = -1;
      imeEnd = -1;
      VoiceController.guard.observe(null);
      refresh();
    }
    @Override
    public void onFinishInput() {
      super.onFinishInput();
      session++;
      compositionKnown = false;
      VoiceController.guard.observe(null);
      refresh();
    }
    @Override
    public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd,
        int candidatesStart, int candidatesEnd) {
      super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
      imeStart = newStart;
      imeEnd = newEnd;
      compositionKnown = true;
      composing = candidatesStart != -1 || candidatesEnd != -1;
      refresh();
    }
  }
  @Override
  protected void onServiceConnected() {
    super.onServiceConnected();
    instance = new java.lang.ref.WeakReference<>(this);
    dragSlop = dp(12);
    gestures = new GestureMachine(350, dragSlop);
    windows = getSystemService(WindowManager.class);
    handler.post(tick);
  }
  @Override
  public void onAccessibilityEvent(AccessibilityEvent event) {
    DestinationGuard.Snapshot target = VoiceController.guard.target();
    if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED && target != null
        && target.packageName.contentEquals(
            event.getPackageName() == null ? "" : event.getPackageName()))
      VoiceController.guard.draftChanged();
    refresh();
  }
  @Override
  public void onInterrupt() {
    VoiceController.interrupt(this);
    hide();
  }
  @Override
  public void onDestroy() {
    handler.removeCallbacksAndMessages(null);
    VoiceController.guard.observe(null);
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
    if (node == null || !node.isEditable() || !node.isFocused() || !node.isVisibleToUser()
        || info == null || !method.getCurrentInputStarted() || node.getPackageName() == null
        || !node.getPackageName().toString().equals(info.packageName)) {
      previousNode = null;
      return null;
    }
    if (previousNode == null || !previousNode.equals(node)) {
      field++;
      previousNode = node;
    }
    boolean secret =
        node.isPassword() || protectedType(info.inputType) || protectedType(node.getInputType())
        || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        || AppStyleClassifier.classify(info.packageName) == AppCategory.SENSITIVE;
    CharSequence text = secret ? null : node.getText();
    int begin = node.getTextSelectionStart(), end = node.getTextSelectionEnd();
    boolean observed = text != null && text.length() <= 65536 && begin >= 0 && end >= 0
        && begin <= text.length() && end <= text.length();
    // Empty fields have no composing characters to finalize or replace. Other unknown states
    // require an explicit Insert.
    boolean empty = text != null && text.length() == 0 && begin == 0 && end == 0;
    boolean composingOrUnknown =
        compositionKnown ? (composing || begin != imeStart || end != imeEnd) : !empty;
    String fingerprint = observed ? DestinationGuard.fingerprint(text) : null;
    boolean multiLine = (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
        && (info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        && (info.imeOptions & EditorInfo.IME_MASK_ACTION) != EditorInfo.IME_ACTION_SEND;
    return new DestinationGuard.Snapshot(info.packageName, node.getWindowId(), "field-" + field,
        session, fingerprint, begin, end, secret, composingOrUnknown, observed, multiLine);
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
    try {
      return s != null && s.requestInsert(generation, text, false);
    } catch (RuntimeException disconnected) {
      // The editor or service can disappear while the final snapshot is taken.
      return false;
    }
  }
  private boolean requestInsert(long generation, String text, boolean explicit) {
    if (text == null || text.isEmpty())
      return false;
    DestinationGuard.Snapshot current = snapshot();
    if (explicit)
      current = explicitSnapshot(current);
    InputMethod method = getInputMethod();
    InputMethod.AccessibilityInputConnection connection =
        method == null ? null : method.getCurrentInputConnection();
    if (connection == null)
      return false;
    DestinationGuard.CommitToken token = VoiceController.guard.claimCommit(generation, current);
    if (token == null)
      return false;
    try {
      connection.commitText(TextPostProcessor.forDestination(text, token.target.multiLine), 1, null);
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }
  private static DestinationGuard.Snapshot explicitSnapshot(DestinationGuard.Snapshot s) {
    if (s == null)
      return null;
    return new DestinationGuard.Snapshot(s.packageName, s.windowId, s.viewId, s.sessionId,
        s.textFingerprint, s.selectionStart, s.selectionEnd, s.protectedField, false, s.observable, s.multiLine);
  }
  /**
   * User explicitly requests insertion here; Android finalizes the keyboard's current composition
   * first.
   */
  public static boolean insertExplicit(String text) {
    VoiceAccessibilityService s = instance.get();
    if (s == null || text == null || text.isBlank() || VoiceController.busy())
      return false;
    DestinationGuard.Snapshot target = explicitSnapshot(s.snapshot());
    if (!DestinationGuard.eligible(target))
      return false;
    long generation = VoiceController.arm(target);
    return s.requestInsert(generation, text, true);
  }
  private void refresh() {
    if (windows == null)
      return;
    boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
    DestinationGuard.Snapshot target = locked ? null : snapshot();
    VoiceController.guard.observe(target);
    if (locked && VoiceController.busy())
      VoiceController.interrupt(this);
    boolean keyboard = false;
    for (AccessibilityWindowInfo w : getWindows())
      if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
        keyboard = true;
        break;
      }
    boolean visible = !locked && Settings.canDrawOverlays(this) && target != null
        && !target.protectedField && keyboard;
    if (!visible) {
      hide();
      return;
    }
    if (!shown) show();
    if (!shown) return;
    applyAppearance();
    String state = VoiceController.status();
    mic.setText(VoiceController.isRecording() ? "Stop" : VoiceController.busy() ? "Wait" : "Mic");
    mic.setContentDescription(
        VoiceController.isRecording() ? "Stop dictation" : "Tap or hold to dictate");
    String action = originalSelected ? "Insert original" : "Insert";
    insert.setText(action);
    insert.setContentDescription(action + " here and finish the current keyboard word");
    boolean available = !VoiceController.busy() && !selectedText().isEmpty();
    insert.setVisibility(available ? View.VISIBLE : View.GONE);
    cancel.setVisibility(VoiceController.sessionActive() ? View.VISIBLE : View.GONE);
    long now = SystemClock.uptimeMillis();
    if (available && copyPending) {
      copyPending = false;
      copyUntil = now + 5000;
    }
    copy.setVisibility(available && now < copyUntil ? View.VISIBLE : View.GONE);
    if (state.equals("Listening") && !previousState.equals(state)) {
      Vibrator vibrator = getSystemService(Vibrator.class);
      if (vibrator != null)
        vibrator.vibrate(VibrationEffect.createOneShot(15, VibrationEffect.DEFAULT_AMPLITUDE));
    }
    previousState = state;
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
      bg.setColor(0xff183c30);
      bg.setCornerRadius(dp(32));
      bg.setStroke(dp(1), 0xff8eddbb);
      bubble.setBackground(bg);
      bubble.setElevation(dp(6));
      mic = new MicButton();
      mic.setOnClickListener(v -> {
        // Accessibility activation has no pointer events.
        long now = SystemClock.uptimeMillis();
        if (beginGesture(now, 0, 0)) dispatch(gestures.onUp(now, 0, 0));
      });
      bubble.addView(mic);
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
      bubble.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
        if (shown && !dragging && r - l != oldR - oldL) positionAtEdge();
      });
      insert.setOnClickListener(v -> {
        if (VoiceController.busy())
          return;
        boolean requested = insertExplicit(selectedText());
        if (requested) selectOriginal(false);
        offerCopy(!requested);
        VoiceController.set("Ready",
            requested ? "Insert requested. Nothing was sent."
                      : "Editor not ready for insertion. Copy is available in Local Voice.");
      });
    }
    layout = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, dp(60),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT);
    layout.gravity = Gravity.TOP | Gravity.LEFT;
    SharedPreferences prefs = getSharedPreferences("bubble", MODE_PRIVATE);
    int screen = windows.getCurrentWindowMetrics().getBounds().width();
    rightEdge = prefs.getBoolean("right", prefs.getInt("x", screen) >= screen / 2);
    layout.x = rightEdge ? screen : 0;
    bubble.setLayoutDirection(rightEdge ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
    sizePercent = 0;
    applyAppearance();
    layout.y = getSharedPreferences("bubble", 0).getInt("y", dp(300));
    clamp();
    try {
      windows.addView(bubble, layout);
      shown = true;
    } catch (RuntimeException e) {
      shown = false;
      VoiceController.set("Setup needed", "Allow the floating button in Android settings.");
    }
  }
  private TextView actionButton(String caption) {
    TextView view = new TextView(this);
    view.setText(caption);
    view.setTextColor(0xff8eddbb);
    view.setGravity(Gravity.CENTER);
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
    for (TextView view : new TextView[]{mic, insert, copy, cancel}) {
      view.setTextSize((view == cancel ? 24 : view == mic ? 16 : 14) * scale);
      view.setMinWidth(Math.round(dp(56) * scale));
      view.setMinHeight(Math.round(dp(52) * scale));
    }
    layout.height = Math.round(dp(52) * scale) + dp(8);
    if (shown) windows.updateViewLayout(bubble, layout);
  }
  private boolean beginGesture(long now, float x, float y) {
    if (gestures.tracking() || (VoiceController.busy() && !VoiceController.isRecording()))
      return false;
    DestinationGuard.Snapshot target = snapshot();
    if (target == null || target.protectedField) return false;
    gestures.onDown(now, x, y, VoiceController.isRecording(), target);
    if (!gestures.tracking()) return false;
    if (!VoiceController.busy()) VoiceController.arm(target);
    return true;
  }
  private final class MicButton extends TextView {
    private GestureMachine.Event tap;
    MicButton() {
      super(VoiceAccessibilityService.this);
      setTextColor(0xffddffed);
      setGravity(Gravity.CENTER);
      setFocusable(false);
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
          layout.x = startX + (int) (x - downX);
          layout.y = startY + (int) (y - downY);
          clamp();
          if (shown)
            windows.updateViewLayout(bubble, layout);
        }
        return true;
      case MotionEvent.ACTION_UP:
        handler.removeCallbacks(held);
        tap = gestures.onUp(now, x, y);
        if (tap.action != GestureMachine.Action.NONE) performClick();
        tap = null;
        if (dragging) {
          dragging = false;
          int screen = windows.getCurrentWindowMetrics().getBounds().width();
          layout.x = BubbleLayoutMath.snapX(layout.x, screen, bubble.getWidth(), dp(4));
          rightEdge = layout.x > dp(4);
          bubble.setLayoutDirection(rightEdge ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
          if (shown) windows.updateViewLayout(bubble, layout);
          getSharedPreferences("bubble", 0)
              .edit()
              .putBoolean("right", rightEdge)
              .putInt("x", layout.x)
              .putInt("y", layout.y)
              .apply();
        }
        return true;
      case MotionEvent.ACTION_POINTER_DOWN:
      case MotionEvent.ACTION_CANCEL:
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
    switch (event.action) {
      case START:
        if (VoiceController.status().equals("Start from app")) {
          startActivity(
              new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else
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
    layout.y = Math.max(dp(32), Math.min(layout.y, bounds.height() - dp(80)));
  }
  private void positionAtEdge() {
    layout.x = rightEdge ? windows.getCurrentWindowMetrics().getBounds().width() : 0;
    clamp();
    windows.updateViewLayout(bubble, layout);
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
