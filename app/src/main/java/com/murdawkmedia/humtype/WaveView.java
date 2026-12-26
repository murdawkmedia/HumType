package com.murdawkmedia.humtype;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/** Bars that carry the voice outward from the middle. At rest they are a still, quiet wave. */
public final class WaveView extends View {
  private static final long STEP_MS = 45;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float[] levels = new float[64];
  private final float bar, gap, hole;
  private final boolean small;
  private int state;
  private long lastStep;

  /** The hole keeps the middle clear for the mic, in dp. */
  public WaveView(Context context, float hole, boolean small) {
    super(context);
    float density = getResources().getDisplayMetrics().density;
    this.small = small;
    this.hole = hole * density;
    bar = (small ? 3 : 4) * density;
    gap = (small ? 3 : 5) * density;
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeWidth(bar);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }
  public void setState(int next) {
    if (state == next) return;
    state = next;
    java.util.Arrays.fill(levels, 0);
    invalidate();
  }
  private float height(int i, long now, boolean moving) {
    if (state == MicView.LISTENING)
      return moving ? .06f + .94f * levels[Math.min(i, levels.length - 1)] : .35f;
    if (state == MicView.WORKING || state == MicView.STARTING)
      return moving ? .1f + .22f * (float) Math.pow(Math.max(0, Math.sin(now / 260.0 - i * .45)), 2) : .15f;
    return .08f + .16f * (float) Math.abs(Math.sin(i * .7 + .6) * Math.sin(i * .23 + 1));
  }
  @Override
  protected void onDraw(Canvas canvas) {
    long now = SystemClock.uptimeMillis();
    boolean moving = ValueAnimator.areAnimatorsEnabled();
    if (state == MicView.LISTENING && now - lastStep >= STEP_MS) {
      lastStep = now;
      System.arraycopy(levels, 0, levels, 1, levels.length - 1);
      levels[0] = VoiceController.level();
    }
    float cx = getWidth() / 2f, cy = getHeight() / 2f, room = getHeight() / 2f - bar;
    int color = state == MicView.LISTENING || state == MicView.STARTING ? Look.CORAL : Look.MINT;
    for (int i = 0; ; i++) {
      float x = hole + (hole == 0 ? 0 : gap) + i * (bar + gap);
      if (x > cx - bar) break;
      float half = room * height(i, now, moving);
      float fade = small ? 1 : 1 - x / cx;
      paint.setColor(color);
      paint.setAlpha(Math.round(230 * Math.min(1, fade * 1.6f) * (state == MicView.IDLE ? .5f : 1)));
      canvas.drawLine(cx + x, cy - half, cx + x, cy + half, paint);
      if (x > 0) canvas.drawLine(cx - x, cy - half, cx - x, cy + half, paint);
    }
    if (state != MicView.IDLE && moving) postInvalidateOnAnimation();
  }
}
