package com.murdawkmedia.humtype.asr;
import android.content.Context;
import android.test.InstrumentationTestCase;
import com.murdawkmedia.humtype.recording.WavCapture;
import java.io.*;
/** Generated speech only; caller supplies verified public model in isolated emulator. */
public final class NativeRecognizerIntegrationTest extends InstrumentationTestCase {
  public void testActualParakeetOfflineRecognition() throws Exception {
    Context context = getInstrumentation().getTargetContext();
    ModelRepository models = new ModelRepository(context);
    assertTrue("Verified model must be staged in isolated emulator", models.isReady());
    File wav = new File(context.getCacheDir(), "generated-speech.wav");
    try (InputStream in = context.getAssets().open("generated-speech.wav");
        OutputStream out = new FileOutputStream(wav)) {
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) != -1) out.write(b, 0, n);
    }
    long start = android.os.SystemClock.elapsedRealtime();
    String text;
    try (LocalRecognizer recognizer = new LocalRecognizer(models.directory())) {
      text = recognizer.transcribe(wav);
      assertTrue(
          "Generated speech should return multiple words", text.trim().split("\\s+").length >= 6);
      byte[] original = new byte[(int) wav.length()];
      try (InputStream bytes = new FileInputStream(wav)) {
        int off = 0, n;
        while (
            off < original.length && (n = bytes.read(original, off, original.length - off)) != -1)
          off += n;
      }
      File longWav = new File(context.getCacheDir(), "generated-long.wav");
      try {
        try (WavCapture out = new WavCapture(longWav, WavCapture.MAX_BYTES)) {
          for (int i = 0; i < 4; i++)
            out.append(
                java.util.Arrays.copyOfRange(original, 44, original.length), original.length - 44);
        }
        String longText = recognizer.transcribe(longWav);
        assertTrue("Long input must exercise bounded native chunks",
            longText.trim().split("\\s+").length >= 20);
        try (WavCapture out = new WavCapture(longWav, WavCapture.MAX_BYTES)) {
          out.append(java.util.Arrays.copyOfRange(original, 44, 44 + 3200), 3200);
        }
        recognizer.transcribe(
            longWav); // A 0.1s generated recording must not crash native feature extraction.
      } finally {
        longWav.delete();
      }
    } finally {
      wav.delete();
    }
    assertNotNull(text);
    assertTrue(
        "Generated speech should return multiple words", text.trim().split("\\s+").length >= 6);
    android.util.Log.i("LocalVoiceFixture",
        "generatedOnly=true words=" + text.trim().split("\\s+").length
            + " elapsedMs=" + (android.os.SystemClock.elapsedRealtime() - start));
  }
}
