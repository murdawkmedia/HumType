package com.murdawkmedia.humtype;
import android.app.Application;
public final class VoiceApplication extends Application {
  @Override
  public void onCreate() {
    super.onCreate();
    ProblemLog.init(this);
  }
  @Override
  public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    CaptureService.trimIdleModel();
  }
}
