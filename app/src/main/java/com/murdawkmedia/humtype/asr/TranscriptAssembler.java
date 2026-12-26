package com.murdawkmedia.humtype.asr;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;

final class TranscriptAssembler {
    interface Decoder { String decode(float[] samples) throws IOException; }
    private TranscriptAssembler() {}
    static String transcribe(File wav, Decoder decoder) throws IOException {
        List<String> chunks = new ArrayList<>();
        try (WavReader reader = new WavReader(wav)) {
            float[] samples;
            while ((samples = reader.nextChunk()) != null) {
                String text = decoder.decode(samples);
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Recognition cancelled");
                if (text == null) throw new IOException("Offline recognizer returned no result");
                chunks.add(text);
            }
        }
        return join(chunks);
    }
    static String join(List<String> chunks) {
        StringBuilder text = new StringBuilder();
        for (String chunk : chunks) {
            if (chunk == null || chunk.trim().isEmpty()) continue;
            if (text.length() > 0) text.append(' ');
            text.append(chunk.trim());
        }
        return text.toString();
    }
}
