package com.murdawkmedia.humtype.core;

/**
 * Decides when to close the microphone after the user taps stop. People tap on their last word,
 * and the phone hands sound over late, so closing at once cuts it off. Times are in milliseconds.
 */
public final class StopTail {
  public static final long MIN = 500, MAX = 1500, QUIET = 300;
  /** Quieter than this is the room or the microphone itself, however quiet the recording is. */
  static final int ROOM = 60;
  private int loudest;
  private long lastVoice;

  public StopTail(long start) {
    lastVoice = start;
  }
  /** Call for every piece of sound. A twelfth of the loudest so far still counts as speaking. */
  public void heard(int peak, long now) {
    loudest = Math.max(loudest, peak);
    if (peak > Math.max(ROOM, loudest / 12)) lastVoice = now;
  }
  public boolean done(long tapped, long now) {
    long since = now - tapped;
    return since >= MAX || since >= MIN && now - lastVoice >= QUIET;
  }
  public long lastVoice() {
    return lastVoice;
  }
  public int loudest() {
    return loudest;
  }
}
