package com.murdawkmedia.humtype.asr;

import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;

public final class RecognitionPipelineTest {
    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("generated-recognition-").toFile();
        File wav = WavReaderTest.wav(dir, "speech.wav", 800000, (short) 10000);
        try {
            int[] calls = {0}; int[] samples = {0};
            String text = TranscriptAssembler.transcribe(wav, chunk -> {
                if (chunk.length > 320000) throw new AssertionError("unbounded input");
                samples[0] += chunk.length;
                return new String[]{" First. ", " ", "Second."}[calls[0]++];
            });
            check("First. Second.".equals(text) && calls[0] == 3 && samples[0] == 800000, "bounded final assembly");
            long length = wav.length(); calls[0] = 0;
            expectIO(() -> TranscriptAssembler.transcribe(wav, chunk -> {
                if (++calls[0] == 2) throw new IOException("generated decoder failure");
                return "Partial";
            }), "partial result escaped on failure");
            check(calls[0] == 2 && wav.length() == length, "failure preserves recording");
            Thread.currentThread().interrupt();
            try { expectIO(() -> TranscriptAssembler.transcribe(wav, chunk -> { throw new AssertionError("decoded cancelled request"); }), "pre-cancel"); }
            finally { Thread.interrupted(); }
            calls[0] = 0;
            try { expectIO(() -> TranscriptAssembler.transcribe(wav, chunk -> { calls[0]++; Thread.currentThread().interrupt(); return "Stale"; }), "cancel during decode"); }
            finally { Thread.interrupted(); }
            check(calls[0] == 1, "cancel stops further decoding");
            check("".equals(TranscriptAssembler.join(Arrays.asList("", " "))), "empty speech");
            System.out.println("RecognitionPipelineTest: PASS (bounded assembly, empty chunks, failed decoder, preserved audio, cancellation)");
        } finally { Files.deleteIfExists(wav.toPath()); Files.deleteIfExists(dir.toPath()); }
    }
    private static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
    interface Action { void run() throws Exception; }
    private static void expectIO(Action a, String message) throws Exception { try { a.run(); } catch (IOException expected) { return; } throw new AssertionError(message); }
}
