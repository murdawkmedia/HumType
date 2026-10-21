package com.murphy.localvoice;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.media.*;
import android.os.*;
import com.murphy.localvoice.accessibility.VoiceAccessibilityService;
import com.murphy.localvoice.asr.*;
import com.murphy.localvoice.recording.WavCapture;
import java.io.*;
import java.util.concurrent.*;

/** Explicit user recording; owns microphone, foreground notification and one recognition job. */
public final class CaptureService extends Service {
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private volatile boolean stop, cancel, interrupted;
  private volatile AudioRecord recorder;
  private volatile Thread jobThread;
  private String pendingState, pendingMessage;
  private boolean running;
  private long generation;
  private static final Object MODEL_LOCK = new Object();
  private static LocalRecognizer cachedModel;
  private static long lastUse;
  private final Runnable captureDeadline = () -> {
    stop = true;
    closeMic();
  };
  private static final String CHANNEL = "dictation";
  private static final int NOTICE = 11;
  @Override
  public void onCreate() {
    super.onCreate();
    getSystemService(NotificationManager.class)
        .createNotificationChannel(new NotificationChannel(
            CHANNEL, "Dictation microphone", NotificationManager.IMPORTANCE_LOW));
  }
  @Override
  public int onStartCommand(Intent intent, int flags, int id) {
    if (intent == null) {
      stopSelf();
      return START_NOT_STICKY;
    }
    String action = intent.getAction();
    if ("INTERRUPT".equals(action)) {
      interrupted = true;
      stop = true;
      closeMic();
      interruptJob();
      if (!running)
        stopSelf();
      return START_NOT_STICKY;
    }
    if ("CANCEL".equals(action)) {
      cancel = true;
      stop = true;
      closeMic();
      interruptJob();
      if (!running)
        stopSelf();
      return START_NOT_STICKY;
    }
    if ("STOP".equals(action)) {
      stop = true;
      closeMic();
      if (!running)
        stopSelf();
      return START_NOT_STICKY;
    }
    if (running)
      return START_NOT_STICKY;
    running = true;
    generation = intent.getLongExtra("generation", -1);
    stop = false;
    cancel = false;
    interrupted = false;
    pendingState = null;
    pendingMessage = null;
    try {
      if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
          != PackageManager.PERMISSION_GRANTED)
        throw new SecurityException();
      startForeground(NOTICE, notification("Starting microphone…"),
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
      worker.execute(() -> {
        jobThread = Thread.currentThread();
        try {
          runSession("RETRY".equals(action));
        } finally {
          jobThread = null;
        }
      });
    } catch (RuntimeException e) {
      VoiceController.guard.cancel();
      VoiceController.set("Start from app",
          "Microphone start was denied. Open Local Voice, check permissions and tap Start "
              + "dictation.");
      try {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      } catch (RuntimeException ignored) {
      }
      finish();
    }
    return START_NOT_STICKY;
  }
  private void runSession(boolean retry) {
    File wav = VoiceController.audio(this);
    String completedText = null;
    try {
      ModelRepository models = new ModelRepository(this);
      if (!models.isReady())
        throw new IOException("MODEL_NOT_READY");
      if (retry)
        WavCapture.recover(wav);
      else
        capture(wav);
      if (interrupted) {
        terminal("Recovery available",
            "Recording interrupted. Saved audio is available for Retry or Discard.");
        return;
      }
      if (cancel) {
        if (wav.exists() && !wav.delete())
          throw new IOException("DISCARD_FAILED");
        terminal("Ready", "Recording cancelled.");
        return;
      }
      if (wav.length() <= 44)
        throw new IOException("NO_AUDIO");
      VoiceController.set("Loading model", "Microphone closed. Loading the offline model…");
      updateNotice("Preparing offline transcription…");
      String text;
      synchronized (MODEL_LOCK) {
        if (cachedModel == null)
          cachedModel = new LocalRecognizer(models.directory());
        VoiceController.set("Transcribing", "Microphone closed. Transcribing on this phone…");
        updateNotice("Transcribing offline…");
        text = cachedModel.transcribe(wav);
        lastUse = SystemClock.elapsedRealtime();
      }
      if (interrupted) {
        terminal("Recovery available",
            "Dictation interrupted. Saved audio is available for Retry or Discard.");
        return;
      }
      if (cancel) {
        if (wav.exists())
          wav.delete();
        terminal("Ready", "Dictation cancelled.");
        return;
      }
      if (text == null || text.isBlank())
        throw new IOException("EMPTY_RESULT");
      completedText = text;
    } catch (Exception | LinkageError e) {
      if (cancel) {
        if (wav.exists())
          wav.delete();
        terminal("Ready", "Dictation cancelled. Previous transcript kept.");
        return;
      }
      if (interrupted) {
        terminal("Recovery available",
            "Dictation interrupted. Saved audio is available for Retry or Discard.");
        return;
      }
      String kind = e.getMessage();
      String detail = "MODEL_NOT_READY".equals(kind)
          ? "Download and verify the offline model in Local Voice first."
          : "No text inserted. Saved audio is available in Local Voice for Retry or Discard.";
      terminal(wav.exists() ? "Recovery available" : "Setup needed", detail);
    } finally {
      closeMic();
      String result = completedText;
      long completedGeneration = generation;
      String next = pendingState, detail = pendingMessage;
      if (result != null)
        VoiceController.MAIN.post(() -> publishResult(result, wav));
      else
        VoiceController.MAIN.post(() -> {
          if (generation != completedGeneration)
            return;
          finish();
          if (interrupted || VoiceController.keepInterruptedAudio())
            VoiceController.set(
                "Recovery available", "Interrupted audio is available for Retry or Discard.");
          else if (cancel) {
            if (wav.exists())
              wav.delete();
            VoiceController.set("Ready", "Dictation cancelled. Previous transcript kept.");
          } else if (next != null)
            VoiceController.set(next, detail);
        });
      VoiceController.MAIN.postDelayed(CaptureService::releaseIdleModel, 120000);
    }
  }
  private void terminal(String next, String message) {
    pendingState = next;
    pendingMessage = message;
  }
  private void interruptJob() {
    Thread t = jobThread;
    if (t != null)
      t.interrupt();
  }
  private void publishResult(String result, File wav) {
    finish();
    VoiceController.publishResult(this, generation, result, cancel, interrupted);
  }
  private void capture(File wav) throws IOException {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
      throw new SecurityException("Microphone permission required");
    int min = AudioRecord.getMinBufferSize(
        16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
    if (min < 0)
      throw new IOException("AUDIO_FORMAT");
    AudioRecord audio = new AudioRecord.Builder()
                            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                            .setAudioFormat(new AudioFormat.Builder()
                                    .setSampleRate(16000)
                                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .build())
                            .setBufferSizeInBytes(Math.max(min * 2, 6400))
                            .build();
    recorder = audio;
    // Do not switch Bluetooth into headset mode. Prefer USB, otherwise the phone microphone.
    AudioDeviceInfo preferred = null;
    for (AudioDeviceInfo d :
        getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_INPUTS)) {
      if (d.getType() == AudioDeviceInfo.TYPE_USB_DEVICE
          || d.getType() == AudioDeviceInfo.TYPE_USB_HEADSET) {
        preferred = d;
        break;
      }
      if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC)
        preferred = d;
    }
    if (preferred != null && !audio.setPreferredDevice(preferred))
      throw new IOException("MIC_ROUTE");
    if (stop || cancel)
      return;
    VoiceController.MAIN.postDelayed(captureDeadline, 600000);
    audio.startRecording();
    byte[] buffer = new byte[3200];
    boolean ready = false;
    try (WavCapture output = new WavCapture(wav, WavCapture.MAX_BYTES)) {
      while (!stop && !cancel && output.bytes() < WavCapture.MAX_BYTES) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED)
          throw new IOException("MIC_PERMISSION_LOST");
        int n = audio.read(buffer, 0, buffer.length, AudioRecord.READ_BLOCKING);
        AudioRecordingConfiguration configuration = audio.getActiveRecordingConfiguration();
        if (configuration != null && configuration.isClientSilenced())
          throw new IOException("MIC_SILENCED");
        if (n < 0) {
          if (stop || cancel)
            break;
          throw new IOException("MIC_READ");
        }
        if (n > 0) {
          output.append(buffer, n);
          if (!ready) {
            ready = true;
            VoiceController.set("Listening", "Listening. Tap to stop or release your hold.");
            updateNotice("Listening — tap Stop when finished");
          }
        }
      }
    } finally {
      closeMic();
    }
  }
  private synchronized void closeMic() {
    VoiceController.microphoneClosed(generation);
    VoiceController.MAIN.removeCallbacks(captureDeadline);
    AudioRecord a = recorder;
    recorder = null;
    if (a != null) {
      try {
        a.stop();
      } catch (IllegalStateException ignored) {
      }
      a.release();
    }
  }
  private Notification notification(String text) {
    PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    PendingIntent stop = PendingIntent.getService(this, 1,
        new Intent(this, CaptureService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent cancel = PendingIntent.getService(this, 2,
        new Intent(this, CaptureService.class).setAction("CANCEL"), PendingIntent.FLAG_IMMUTABLE);
    return new Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_mic)
        .setContentTitle("Local Voice")
        .setContentText(text)
        .setContentIntent(open)
        .setOngoing(true)
        .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
        .addAction(new Notification.Action.Builder(null, "Cancel", cancel).build())
        .build();
  }
  private void updateNotice(String text) {
    getSystemService(NotificationManager.class).notify(NOTICE, notification(text));
  }
  private void finish() {
    running = false;
    VoiceController.retireSession(generation);
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf();
  }
  public static void trimIdleModel() {
    if (!VoiceController.busy())
      synchronized (MODEL_LOCK) {
        if (cachedModel != null) {
          cachedModel.close();
          cachedModel = null;
        }
      }
  }
  public static void releaseIdleModel() {
    if (!VoiceController.busy())
      synchronized (MODEL_LOCK) {
        if (cachedModel != null && SystemClock.elapsedRealtime() - lastUse >= 120000) {
          cachedModel.close();
          cachedModel = null;
        }
      }
  }
  @Override
  public void onDestroy() {
    if (running) {
      interrupted = true;
      VoiceController.guard.cancel();
      interruptJob();
    }
    stop = true;
    closeMic();
    worker.shutdown();
    super.onDestroy();
  }
  @Override
  public IBinder onBind(Intent i) {
    return null;
  }
}
