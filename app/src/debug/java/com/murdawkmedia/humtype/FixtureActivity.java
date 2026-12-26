package com.murdawkmedia.humtype;
import android.app.Activity;
import android.os.Bundle;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
/** Debug-only generated editor fixture, absent from personal release. */
public final class FixtureActivity extends Activity {
  public EditText editor, other;
  public int sends;
  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    // Some emulators crash when Android reads the screen for a task thumbnail.
    setRecentsScreenshotEnabled(false);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    editor = new EditText(this);
    editor.setId(R.id.fixture_editor);
    editor.setSingleLine(false);
    editor.setText(getIntent().getBooleanExtra("empty", false) ? "" : "before after");
    editor.setSelection(Math.min(7, editor.length()));
    editor.setOnEditorActionListener((v, a, e) -> {
      sends++;
      return true;
    });
    root.addView(editor);
    other = new EditText(this);
    other.setId(R.id.fixture_other);
    other.setText("other");
    root.addView(other);
    setContentView(root);
    editor.requestFocus();
    editor.postDelayed(()
                           -> getSystemService(InputMethodManager.class)
                               .showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT),
        300);
  }
}
