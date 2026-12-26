package com.murdawkmedia.humtype.fixture;
import android.app.Activity;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import android.view.inputmethod.InputMethodManager;
/** Standalone editor in test APK, for release checks with no instrumentation running. */
public final class StandaloneEditorActivity extends Activity {
  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(24, 80, 24, 24);
    TextView heading = new TextView(this);
    heading.setText("Generated editor · no account or messages");
    heading.setTextSize(20);
    box.addView(heading);
    EditText input = new EditText(this);
    input.setMinLines(4);
    input.setGravity(Gravity.TOP);
    input.setHint("Synthetic test field");
    box.addView(input);
    TextView sends = new TextView(this);
    sends.setText("Send events: 0");
    box.addView(sends);
    input.setOnEditorActionListener((v, a, e) -> {
      sends.setText("Unexpected send action");
      return true;
    });
    setContentView(box);
    input.requestFocus();
    getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    input.postDelayed(()
                          -> getSystemService(InputMethodManager.class)
                              .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT),
        300);
  }
}
