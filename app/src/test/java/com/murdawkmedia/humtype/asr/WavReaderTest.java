package com.murdawkmedia.humtype.asr;

import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;

/** Generated PCM only. Standalone entry point avoids Android/native test dependencies. */
public final class WavReaderTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("generated-wav-").toFile();
        try {
            File valid = wav(dir, "valid.wav", 32001, (short) 16384);
            try (WavReader reader = new WavReader(valid)) {
                float[] chunk = reader.nextChunk();
                check(chunk.length == 32001, "all samples retained");
                check(chunk[0] == .5f && chunk[32000] == .5f, "PCM scaling");
                check(reader.nextChunk() == null, "end of recording");
            }
            File partial = wav(dir, "partial.wav", 8000, (short) 1);
            check(WavReader.canSalvage(partial, "MIC_SILENCED"), "salvage at half second");
            check(WavReader.canSalvage(partial, "MIC_ROUTE"), "salvage on route loss");
            check(!WavReader.canSalvage(partial, "MIC_PERMISSION_LOST"), "no permission bypass");
            check(!WavReader.canSalvage(wav(dir, "short.wav", 7999, (short) 1), "MIC_ROUTE"),
                    "short partial stays for retry");
            try (RandomAccessFile f = new RandomAccessFile(partial, "rw")) { f.writeByte(0); }
            expectIOException(() -> WavReader.canSalvage(partial, "MIC_ROUTE"), "invalid partial");
            rejects(dir, "riff", 0, new byte[]{'N'});
            rejects(dir, "wave", 8, new byte[]{'N'});
            rejects(dir, "format", 20, new byte[]{3, 0});
            rejects(dir, "stereo", 22, new byte[]{2, 0});
            rejects(dir, "rate", 24, new byte[]{0x44, (byte) 0xac, 0, 0});
            rejects(dir, "byte-rate", 28, new byte[]{1, 0, 0, 0});
            rejects(dir, "alignment", 32, new byte[]{4, 0});
            rejects(dir, "bits", 34, new byte[]{8, 0});
            rejects(dir, "odd-data", 40, new byte[]{3, 0, 0, 0});
            rejects(dir, "length", 4, new byte[]{1, 0, 0, 0});
            rejects(dir, "unbounded-chunk", 40, new byte[]{(byte) 255, (byte) 255, (byte) 255, 0x7f});
            File empty = wav(dir, "empty.wav", 0, (short) 0);
            expectIOException(() -> { try (WavReader ignored = new WavReader(empty)) {} }, "empty recording");
            File truncated = wav(dir, "truncated.wav", 2, (short) 0);
            try (RandomAccessFile f = new RandomAccessFile(truncated, "rw")) { f.setLength(f.length() - 1); }
            expectIOException(() -> { try (WavReader ignored = new WavReader(truncated)) {} }, "truncation");
            File over = wav(dir, "over.wav", 1, (short) 0);
            try (RandomAccessFile f = new RandomAccessFile(over, "rw")) {
                f.setLength(44 + WavReader.MAX_PCM_BYTES + 2); f.seek(4); le32(f, f.length() - 8);
                f.seek(40); le32(f, WavReader.MAX_PCM_BYTES + 2);
            }
            expectIOException(() -> { try (WavReader ignored = new WavReader(over)) {} }, "ten minute ceiling");
            File maximum = wav(dir, "maximum.wav", 1, (short) 0);
            try (RandomAccessFile f = new RandomAccessFile(maximum, "rw")) {
                f.setLength(44 + WavReader.MAX_PCM_BYTES); f.seek(4); le32(f, f.length() - 8);
                f.seek(40); le32(f, WavReader.MAX_PCM_BYTES);
            }
            long count = 0;
            try (WavReader reader = new WavReader(maximum)) {
                float[] chunk;
                while ((chunk = reader.nextChunk()) != null) { check(chunk.length > 0 && chunk.length <= 320000, "bounded native input"); count += chunk.length; }
            }
            check(count == 9600000, "maximum recording has no sample loss");
            File speech = wav(dir, "speech.wav", 700000, (short) 10000);
            try (RandomAccessFile f = new RandomAccessFile(speech, "rw")) { f.seek(44 + 280000 * 2); f.write(new byte[3200]); }
            count = 0;
            try (WavReader reader = new WavReader(speech)) {
                float[] first = reader.nextChunk(); check(first.length == 281600, "cut at quiet boundary"); count += first.length;
                float[] chunk; while ((chunk = reader.nextChunk()) != null) { check(chunk.length <= 320000, "speech chunk bound"); count += chunk.length; }
            }
            check(count == 700000, "quiet boundary preserves samples");
            File metadata = wav(dir, "metadata.wav", 3, (short) -32768);
            byte[] original = Files.readAllBytes(metadata.toPath());
            try (RandomAccessFile f = new RandomAccessFile(metadata, "rw")) {
                f.setLength(0); f.write(original, 0, 12); f.writeBytes("JUNK"); le32(f, 1); f.write(new byte[]{5, 0}); f.write(original, 12, original.length - 12);
                f.seek(4); le32(f, f.length() - 8);
            }
            try (WavReader reader = new WavReader(metadata)) { check(Arrays.equals(reader.nextChunk(), new float[]{-1f, -1f, -1f}), "odd metadata padding"); }
            check("First. Second.".equals(TranscriptAssembler.join(Arrays.asList(" First. ", "", "Second."))), "assemble final chunks");
            System.out.println("WavReaderTest: PASS (" + checks + " checks; generated PCM, malformed headers, ten minute bound, quiet splits, assembly)");
        } finally { for (File f : dir.listFiles()) Files.deleteIfExists(f.toPath()); Files.deleteIfExists(dir.toPath()); }
    }
    private static void rejects(File dir, String name, long offset, byte[] bytes) throws Exception {
        File file = wav(dir, name + ".wav", 2, (short) 0);
        try (RandomAccessFile f = new RandomAccessFile(file, "rw")) { f.seek(offset); f.write(bytes); }
        expectIOException(() -> { try (WavReader ignored = new WavReader(file)) {} }, name);
    }
    static File wav(File dir, String name, int samples, short value) throws IOException {
        File path = new File(dir, name);
        try (RandomAccessFile f = new RandomAccessFile(path, "rw")) {
            f.writeBytes("RIFF"); le32(f, 36L + samples * 2L); f.writeBytes("WAVEfmt "); le32(f, 16); le16(f, 1); le16(f, 1);
            le32(f, 16000); le32(f, 32000); le16(f, 2); le16(f, 16); f.writeBytes("data"); le32(f, samples * 2L);
            byte[] block = new byte[Math.min(samples * 2, 32768)];
            for (int i = 0; i < block.length; i += 2) { block[i] = (byte) value; block[i + 1] = (byte) (value >> 8); }
            long bytes = samples * 2L;
            while (bytes > 0) { int n = (int) Math.min(block.length, bytes); f.write(block, 0, n); bytes -= n; }
        }
        return path;
    }
    static void le16(RandomAccessFile f, int n) throws IOException { f.writeShort(Short.reverseBytes((short) n)); }
    static void le32(RandomAccessFile f, long n) throws IOException { f.writeInt(Integer.reverseBytes((int) n)); }
    static void check(boolean yes, String message) { checks++; if (!yes) throw new AssertionError(message); }
    interface Action { void run() throws Exception; }
    static void expectIOException(Action action, String message) throws Exception {
        try { action.run(); } catch (IOException expected) { checks++; return; }
        throw new AssertionError("accepted " + message);
    }
}
