package com.murdawkmedia.humtype;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;

/** The round mic, in the app and in the floating button. Shape as well as colour shows the state. */
public class MicView extends View {
  public static final int IDLE = 0, STARTING = 1, LISTENING = 2, WORKING = 3;
  private static final int MINT = 0xff8eddbb, CORAL = 0xffff8a70, INK = 0xff0d2019;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF box = new RectF();
  private final Drawable icon;
  private int state;
  private float ring;
  private final float size;

  /** Size of the disc within the view. The rest is for the moving ring. */
  public MicView(Context context, float size) {
    super(context);
    this.size = size;
    icon = context.getDrawable(R.drawable.ic_mic).mutate();
    setFocusable(false);
  }
  public static int currentState() {
    if (VoiceController.status().equals("Finishing") && VoiceController.busy()) return WORKING;
    if (VoiceController.isRecording())
      return VoiceController.status().equals("Listening") ? LISTENING : STARTING;
    return VoiceController.busy() ? WORKING : IDLE;
  }
  public void setState(int next) {
    if (state == next) return;
    state = next;
    ring = 0;
    invalidate();
  }
  @Override
  public CharSequence getAccessibilityClassName() {
    return Button.class.getName();
  }
  @Override
  protected void drawableStateChanged() {
    super.drawableStateChanged();
    invalidate();
  }
  @Override
  protected void onDraw(Canvas canvas) {
    float cx = getWidth() / 2f, cy = getHeight() / 2f, full = Math.min(cx, cy);
    float disc = full * (isPressed() ? size - .05f : size);
    boolean moving = ValueAnimator.areAnimatorsEnabled();
    paint.setStyle(Paint.Style.FILL);
    if (state == LISTENING) {
      float level = VoiceController.level();
      ring += (level - ring) * (level > ring ? .5f : .12f);
      paint.setColor(CORAL);
      paint.setAlpha(80);
      canvas.drawCircle(cx, cy, disc + (full - disc) * (moving ? .25f + .75f * ring : .6f), paint);
    }
    paint.setColor(state == IDLE ? MINT : state == WORKING ? 0xff24513f : CORAL);
    paint.setAlpha(isEnabled() ? 255 : 90);
    canvas.drawCircle(cx, cy, disc, paint);
    if (state == LISTENING) {
      float half = disc * .3f;
      box.set(cx - half, cy - half, cx + half, cy + half);
      paint.setColor(INK);
      canvas.drawRoundRect(box, half * .35f, half * .35f, paint);
    } else {
      int half = Math.round(disc * .56f);
      icon.setTint(state == WORKING ? MINT : INK);
      icon.setBounds(Math.round(cx) - half, Math.round(cy) - half, Math.round(cx) + half, Math.round(cy) + half);
      icon.draw(canvas);
    }
    if (state == STARTING || state == WORKING) {
      float stroke = (full - disc) * .4f, radius = full - stroke;
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(stroke);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setColor(state == WORKING ? MINT : CORAL);
      box.set(cx - radius, cy - radius, cx + radius, cy + radius);
      float turn = moving ? (SystemClock.uptimeMillis() % 1100) * 360f / 1100 : 270;
      canvas.drawArc(box, turn, 100, false, paint);
    }
    if (state != IDLE && moving) postInvalidateOnAnimation();
  }
}
