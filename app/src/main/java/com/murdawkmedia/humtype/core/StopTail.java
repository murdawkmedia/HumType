package com.murdawkmedia.humtype.core;

/**
 * Decides when to close the microphone, after the user taps stop or once they have gone quiet.
 * People tap on their last word, and the phone hands sound over late, so closing at once cuts it
 * off. Times are in milliseconds.
 */
public final class StopTail {
  public static final long MIN = 500, MAX = 1500, QUIET = 300;
  /** Quieter than this is the room or the microphone itself, however quiet the recording is. */
  static final int ROOM = 60;
  /** Speech, not a bump or a buzz: this loud, in this many pieces of a tenth of a second. */
  static final int SPEECH = 400, PIECES = 3;
  private int loudest, spoken;
  private long lastVoice;

  public StopTail(long start) {
    lastVoice = start;
  }
  /** Call for every piece of sound. A twelfth of the loudest so far still counts as speaking. */
  public void heard(int peak, long now) {
    loudest = Math.max(loudest, peak);
    if (peak > Math.max(ROOM, loudest / 12)) lastVoice = now;
    if (peak > SPEECH) spoken++;
  }
  public boolean done(long tapped, long now) {
    long since = now - tapped;
    return since >= MAX || since >= MIN && now - lastVoice >= QUIET;
  }
  /** True once someone has spoken and then been quiet this long. Never before the first words. */
  public boolean wentQuiet(long quiet, long now) {
    return spoken >= PIECES && now - lastVoice >= quiet;
  }
  public long lastVoice() {
    return lastVoice;
  }
  public int loudest() {
    return loudest;
  }
}
