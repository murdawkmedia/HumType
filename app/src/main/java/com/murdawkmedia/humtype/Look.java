package com.murdawkmedia.humtype;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;

/** The app's few building blocks: cards, pill buttons, switches and segmented choices. */
final class Look {
  static final int GROUND = 0xff0b1713, CARD = 0xff16261f, RAISED = 0xff243b31, LINE = 0x14ffffff, MINT = 0xff8eddbb,
      CREAM = 0xfff4efe3, MUTED = 0xffa9bdb3, CORAL = 0xffff8a70, INK = 0xff0d2019;
  private final Activity screen;
  private final Typeface display;

  Look(Activity screen) {
    this.screen = screen;
    this.display = screen.getResources().getFont(R.font.heading);
  }
  int dp(int v) {
    return Math.round(v * screen.getResources().getDisplayMetrics().density);
  }
  private GradientDrawable shape(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }
  private Drawable pressable(Drawable shape, int radius) {
    return new RippleDrawable(ColorStateList.valueOf(0x338eddbb), shape, shape(0xffffffff, radius));
  }
  LinearLayout card(LinearLayout body) {
    LinearLayout card = new LinearLayout(screen);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setBackground(shape(CARD, 28));
    card.setPadding(dp(20), dp(12), dp(20), dp(12));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.setMargins(dp(16), 0, dp(16), dp(24));
    body.addView(card, p);
    return card;
  }
  /** A quiet title above its card. */
  LinearLayout card(LinearLayout body, String title) {
    TextView t = text(body, title, 14, MINT);
    t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    t.setAccessibilityHeading(true);
    t.setPadding(dp(36), 0, dp(36), dp(8));
    return card(body);
  }
  void divider(LinearLayout card) {
    View line = new View(screen);
    line.setBackgroundColor(LINE);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(1));
    p.setMargins(0, dp(6), 0, dp(6));
    card.addView(line, p);
  }
  /** The rounded sheet that fills the lower part of the home screen. */
  Drawable sheet() {
    GradientDrawable d = shape(CARD, 0);
    float r = dp(32);
    d.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
    return d;
  }
  /** Light behind the mic, warm while it listens. */
  Drawable glow(int color) {
    GradientDrawable d = new GradientDrawable();
    d.setGradientType(GradientDrawable.RADIAL_GRADIENT);
    d.setGradientRadius(dp(160)); // Fades out inside its view, so no edge shows.
    d.setColors(new int[] {color & 0x00ffffff | 0x48000000, color & 0x00ffffff | 0x14000000, color & 0x00ffffff});
    return d;
  }
  ImageButton icon(LinearLayout line, int picture, String name, Runnable action) {
    ImageButton b = new ImageButton(screen);
    b.setImageResource(picture);
    b.setImageTintList(ColorStateList.valueOf(CREAM));
    b.setBackground(pressable(shape(0, 24), 24));
    b.setContentDescription(name);
    b.setTooltipText(name);
    b.setOnClickListener(v -> action.run());
    line.addView(b, new LinearLayout.LayoutParams(dp(48), dp(48)));
    return b;
  }
  /** A small picture in front of a button's words. */
  void picture(Button b, int picture, boolean filled) {
    Drawable d = screen.getDrawable(picture).mutate();
    d.setTint(filled ? INK : MINT);
    d.setBounds(0, 0, dp(18), dp(18));
    android.text.SpannableString words = new android.text.SpannableString("   " + b.getText());
    words.setSpan(new android.text.style.ImageSpan(d, android.text.style.ImageSpan.ALIGN_CENTER),
        0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    b.setContentDescription(b.getText());
    b.setText(words);
  }
  TextView heading(LinearLayout parent, String text, int size) {
    TextView t = text(parent, text, size, CREAM);
    t.setTypeface(display);
    t.setAccessibilityHeading(true);
    return t;
  }
  TextView text(LinearLayout parent, String text, int size, int color) {
    TextView t = new TextView(screen);
    t.setText(text);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setLineSpacing(0, 1.12f);
    parent.addView(t);
    return t;
  }
  TextView hint(LinearLayout parent, String text) {
    TextView t = text(parent, text, 14, MUTED);
    t.setPadding(0, 0, 0, dp(8));
    return t;
  }
  LinearLayout line(LinearLayout parent) {
    LinearLayout line = new LinearLayout(screen);
    line.setGravity(Gravity.CENTER_VERTICAL);
    parent.addView(line, new LinearLayout.LayoutParams(-1, -2));
    return line;
  }
  /** Buttons in one line share the width. The filled one is the main action. */
  Button button(LinearLayout line, String text, boolean filled, Runnable action) {
    Button b = new Button(screen);
    b.setText(text);
    b.setAllCaps(false);
    b.setTextSize(15);
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setTextColor(filled ? INK : MINT);
    b.setBackground(pressable(shape(filled ? MINT : RAISED, 24), 24));
    b.setStateListAnimator(null);
    b.setMinHeight(dp(48));
    b.setMinimumHeight(dp(48));
    b.setPadding(dp(16), dp(8), dp(16), dp(8));
    b.setOnClickListener(v -> action.run());
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
    line.setPadding(0, dp(10), 0, 0);
    if (line.getChildCount() > 0) p.setMarginStart(dp(10));
    line.addView(b, p);
    return b;
  }
  /** A tappable row: title, a detail under it and a short state on the right. */
  TextView[] row(LinearLayout parent, String title, Runnable action) {
    LinearLayout row = line(parent);
    row.setMinimumHeight(dp(56));
    row.setPadding(dp(12), dp(8), dp(12), dp(8));
    row.setBackground(pressable(shape(0, 16), 16));
    ((LinearLayout.LayoutParams) row.getLayoutParams()).setMargins(-dp(12), 0, -dp(12), 0);
    LinearLayout words = new LinearLayout(screen);
    words.setOrientation(LinearLayout.VERTICAL);
    row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
    text(words, title, 16, CREAM);
    TextView detail = text(words, "", 14, MUTED);
    TextView state = text(row, "", 15, MINT);
    ImageView arrow = new ImageView(screen);
    arrow.setImageResource(R.drawable.ic_next);
    arrow.setImageTintList(ColorStateList.valueOf(MUTED));
    row.addView(arrow, new LinearLayout.LayoutParams(dp(24), dp(24)));
    state.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    state.setPadding(dp(12), 0, 0, 0);
    row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
      @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(v, info);
        info.setClassName(Button.class.getName());
      }
    });
    row.setOnClickListener(v -> action.run());
    return new TextView[] {detail, state};
  }
  Switch toggle(LinearLayout parent, String title, boolean on, java.util.function.Consumer<Boolean> save) {
    Switch s = new Switch(screen);
    s.setText(title);
    s.setTextSize(16);
    s.setTextColor(CREAM);
    s.setMinHeight(dp(48));
    s.setChecked(on);
    int[][] states = {{android.R.attr.state_checked}, {}};
    s.setThumbTintList(new ColorStateList(states, new int[] {MINT, MUTED}));
    s.setTrackTintList(new ColorStateList(states, new int[] {0xff5fae8d, 0xff6b8077}));
    s.setOnCheckedChangeListener((v, checked) -> save.accept(checked));
    parent.addView(s, new LinearLayout.LayoutParams(-1, -2));
    return s;
  }
  RadioGroup choice(LinearLayout parent, String label, String[] names, int selected, IntConsumer save) {
    RadioGroup group = new RadioGroup(screen);
    group.setOrientation(LinearLayout.HORIZONTAL);
    group.setBackground(shape(GROUND, 26));
    group.setPadding(dp(3), dp(3), dp(3), dp(3));
    group.setContentDescription(label);
    for (int i = 0; i < names.length; i++) {
      RadioButton b = new RadioButton(screen);
      int index = i;
      b.setId(View.generateViewId());
      b.setText(names[i]);
      b.setTextSize(14);
      b.setGravity(Gravity.CENTER);
      b.setButtonDrawable(null);
      b.setMinHeight(dp(48));
      b.setPadding(dp(4), 0, dp(4), 0);
      b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
      int[][] states = {{android.R.attr.state_checked}, {}};
      b.setTextColor(new ColorStateList(states, new int[] {CREAM, MUTED}));
      StateListDrawable back = new StateListDrawable();
      back.addState(states[0], shape(0xff31584a, 23));
      back.addState(states[1], shape(0, 23));
      b.setBackground(pressable(back, 23));
      group.addView(b, new RadioGroup.LayoutParams(0, -2, 1));
      b.setChecked(i == selected);
      b.setOnClickListener(v -> save.accept(index));
    }
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(4);
    p.bottomMargin = dp(8);
    parent.addView(group, p);
    return group;
  }
  /** Leaves unchanged text alone, so a selection or a screen reader is not disturbed. */
  static void show(TextView view, String text) {
    if (!text.contentEquals(view.getText())) view.setText(text);
  }
  static void visible(View view, boolean on) {
    view.setVisibility(on ? View.VISIBLE : View.GONE);
  }
}
