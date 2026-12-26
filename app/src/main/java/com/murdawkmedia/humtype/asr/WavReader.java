package com.murdawkmedia.humtype.asr;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Strict, bounded reader for the app's finalized PCM16 mono 16 kHz recording. */
public final class WavReader implements AutoCloseable {
    static final int SAMPLE_RATE = 16000;
    static final int MAX_CHUNK_SAMPLES = SAMPLE_RATE * 20;
    static final long MAX_PCM_BYTES = SAMPLE_RATE * 2L * 600;
    private static final long MAX_FILE_BYTES = MAX_PCM_BYTES + 65536;
    private final RandomAccessFile file;
    private final long fileLength;
    private long dataOffset;
    private long dataBytes;
    private long consumedSamples;

    /** Only auto-decode a finalized, structurally valid half-second or more. */
    public static boolean canSalvage(File path, String reason) throws IOException {
        if (!"MIC_SILENCED".equals(reason) && !"MIC_ROUTE".equals(reason)) return false;
        try (WavReader reader = new WavReader(path)) {
            return reader.dataBytes >= SAMPLE_RATE; // 0.5 s × 16,000 samples/s × 2 bytes
        }
    }

    WavReader(File path) throws IOException {
        file = new RandomAccessFile(path, "r");
        fileLength = file.length();
        try { validate(); } catch (IOException | RuntimeException failure) { file.close(); throw failure; }
    }

    private void validate() throws IOException {
        if (fileLength < 44 || fileLength > MAX_FILE_BYTES) throw invalid();
        if (!"RIFF".equals(tag()) || uint32() != fileLength - 8 || !"WAVE".equals(tag())) throw invalid();
        boolean hasFormat = false;
        boolean hasData = false;
        int chunks = 0;
        while (file.getFilePointer() < fileLength) {
            if (++chunks > 4096 || fileLength - file.getFilePointer() < 8) throw invalid();
            String name = tag();
            long size = uint32();
            long start = file.getFilePointer();
            long padded = size + (size & 1);
            if (padded > fileLength - start) throw invalid();
            if ("fmt ".equals(name)) {
                if (hasFormat || size != 16) throw invalid();
                if (uint16() != 1 || uint16() != 1 || uint32() != SAMPLE_RATE
                        || uint32() != SAMPLE_RATE * 2L || uint16() != 2 || uint16() != 16) throw invalid();
                hasFormat = true;
            } else if ("data".equals(name)) {
                if (!hasFormat || hasData || size == 0 || (size & 1) != 0 || size > MAX_PCM_BYTES) throw invalid();
                dataOffset = start;
                dataBytes = size;
                hasData = true;
            }
            file.seek(start + padded);
        }
        if (!hasFormat || !hasData || file.getFilePointer() != fileLength) throw invalid();
    }

    float[] nextChunk() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Recognition cancelled");
        if (file.length() != fileLength) throw new IOException("Recording changed during recognition");
        long remaining = dataBytes / 2 - consumedSamples;
        if (remaining == 0) return null;
        int count = (int) Math.min(MAX_CHUNK_SAMPLES, remaining);
        byte[] pcm = new byte[count * 2];
        file.seek(dataOffset + consumedSamples * 2);
        file.readFully(pcm);
        float[] samples = new float[count];
        for (int i = 0; i < count; i++) {
            short value = (short) ((pcm[2 * i] & 255) | (pcm[2 * i + 1] << 8));
            samples[i] = value / 32768.0f;
        }
        int cut = count;
        if (remaining > MAX_CHUNK_SAMPLES) {
            // Prefer a quiet 100 ms window in the final five seconds. No overlap or discarded audio.
            double bestEnergy = .008 * .008;
            for (int start = SAMPLE_RATE * 15; start + 1600 <= count; start += 1600) {
                double energy = 0;
                for (int i = start; i < start + 1600; i++) energy += samples[i] * samples[i];
                energy /= 1600;
                if (energy <= bestEnergy) { bestEnergy = energy; cut = start + 1600; }
            }
        }
        consumedSamples += cut;
        return cut == count ? samples : Arrays.copyOf(samples, cut);
    }

    private String tag() throws IOException {
        byte[] bytes = new byte[4]; file.readFully(bytes);
        return new String(bytes, StandardCharsets.US_ASCII);
    }
    private int uint16() throws IOException { return Short.toUnsignedInt(Short.reverseBytes(file.readShort())); }
    private long uint32() throws IOException { return Integer.toUnsignedLong(Integer.reverseBytes(file.readInt())); }
    private static IOException invalid() { return new IOException("Expected a complete PCM16 mono 16 kHz WAV, up to ten minutes"); }
    @Override public void close() throws IOException { file.close(); }
}
