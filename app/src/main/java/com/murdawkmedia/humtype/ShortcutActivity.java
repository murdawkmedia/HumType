package com.murdawkmedia.humtype;

import android.app.Activity;
import android.os.Bundle;
import com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService;

/**
 * Where Android's accessibility shortcut lands. It shows nothing. The manifest lets only the system
 * open it, so another app cannot start the microphone.
 */
public final class ShortcutActivity extends Activity {
  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    VoiceAccessibilityService.toggle(getApplicationContext());
    finish();
  }
}
