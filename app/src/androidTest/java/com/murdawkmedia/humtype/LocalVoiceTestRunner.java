package com.murdawkmedia.humtype;
import android.app.UiAutomation;
import android.os.*;
import android.test.InstrumentationTestRunner;
import java.io.*;
/**
 * Rebind accessibility after instrumentation restarts target process, in an owned emulator only.
 */
public final class LocalVoiceTestRunner extends InstrumentationTestRunner {
  private boolean isolated;
  @Override
  public void onCreate(Bundle args) {
    isolated = "true".equals(args.getString("localVoiceIsolatedEmulator"));
    super.onCreate(args);
  }
  @Override
  public void onStart() {
    if (!isolated || !Build.HARDWARE.equals("ranchu"))
      throw new IllegalStateException(
          "This fixture may run only on the explicitly isolated ranchu emulator");
    UiAutomation automation =
        getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    try {
      shell(automation, "settings put secure enabled_accessibility_services ''");
      // Settings observers are asynchronous. Wait for the disabled state to be
      // consumed, so an old crashed binding cannot survive a coalesced off/on.
      long deadline = SystemClock.uptimeMillis() + 10000;
      while (shell(automation, "dumpsys accessibility").lines().anyMatch(
          line -> line.contains("Enabled services:") && line.contains("com.murdawkmedia.humtype"))) {
        if (SystemClock.uptimeMillis() >= deadline)
          throw new IOException("Fixture service did not disable");
        Thread.sleep(50);
      }
      shell(automation,
          "settings put secure enabled_accessibility_services com.murdawkmedia.humtype/com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService");
      shell(automation, "settings put secure accessibility_enabled 1");
      deadline = SystemClock.uptimeMillis() + 10000;
      while (!com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService.connected()) {
        if (SystemClock.uptimeMillis() >= deadline)
          throw new IOException("Fixture service did not bind");
        Thread.sleep(50);
      }
    } catch (Exception e) {
      throw new RuntimeException("Isolated accessibility fixture setup failed", e);
    }
    super.onStart();
  }
  private String shell(UiAutomation automation, String cmd) throws IOException {
    try (InputStream in =
             new ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(cmd))) {
      byte[] bytes = new byte[1024];
      ByteArrayOutputStream output = new ByteArrayOutputStream();
      int total = 0, n;
      while ((n = in.read(bytes)) != -1) {
        total += n;
        if (total > 65536)
          throw new IOException("Fixture output bound");
        output.write(bytes, 0, n);
      }
      return output.toString(java.nio.charset.StandardCharsets.UTF_8);
    }
  }
}
