package com.murdawkmedia.humtype.asr;

import java.io.IOException;

public final class NativeInputTest {
    public static void main(String[] args) throws Exception {
        float[] shortAudio = {.25f, -.5f};
        float[] padded = NativeInput.prepare(shortAudio);
        check(padded.length == 16000, "short native input must provide feature frames");
        check(padded[0] == .25f && padded[1] == -.5f && padded[15999] == 0f, "preserve samples and pad only silence");
        check(shortAudio.length == 2, "original audio untouched");
        float[] maximum = new float[320000];
        check(NativeInput.prepare(maximum) == maximum, "maximum input needs no copy");
        reject(new float[0]); reject(new float[320001]);
        System.out.println("NativeInputTest: PASS (short audio feature safety, unchanged samples, silence padding, twenty second cap)");
    }
    private static void reject(float[] input) throws Exception { try { NativeInput.prepare(input); } catch (IOException expected) { return; } throw new AssertionError("invalid native input accepted"); }
    private static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
}
