package com.murdawkmedia.humtype.core;

/** Horizontal coordinates in pixels, measured from the physical left edge. */
public final class BubbleLayoutMath {
  private BubbleLayoutMath() {}

  public static int clampX(int x, int screen, int width, int margin) {
    int room = Math.max(0, screen - width);
    int inset = Math.min(room / 2, margin);
    return Math.max(inset, Math.min(x, room - inset));
  }

  public static int snapX(int x, int screen, int width, int margin) {
    return clampX(2L * x < screen - width ? 0 : screen, screen, width, margin);
  }
}
