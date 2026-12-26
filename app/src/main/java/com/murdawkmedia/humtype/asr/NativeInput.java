package com.murdawkmedia.humtype.asr;

import java.io.IOException;
import java.util.Arrays;

final class NativeInput {
    private NativeInput() {}
    static float[] prepare(float[] samples) throws IOException {
        if (samples.length == 0 || samples.length > WavReader.MAX_CHUNK_SAMPLES) throw new IOException("Invalid native audio chunk length");
        // NeMo feature extraction requires frames. Pad a very short final chunk, preserving its audio.
        return samples.length < WavReader.SAMPLE_RATE ? Arrays.copyOf(samples, WavReader.SAMPLE_RATE) : samples;
    }
}
