package com.murdawkmedia.humtype;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.media.*;
import android.os.*;
import com.murdawkmedia.humtype.accessibility.VoiceAccessibilityService;
import com.murdawkmedia.humtype.asr.*;
import com.murdawkmedia.humtype.core.StopTail;
import com.murdawkmedia.humtype.core.TextPostProcessor;
import com.murdawkmedia.humtype.recording.WavCapture;
import java.io.*;
import java.util.concurrent.*;

/** Explicit user recording; owns microphone, foreground notification and one recognition job. */
public final class CaptureService extends Service {
  private final ExecutorService sessions = Executors.newSingleThreadExecutor();
  // Native model state lives exclusively on this worker, across service restarts.
  private static final ExecutorService RECOGNITION = Executors.newSingleThreadExecutor();
  private Future<?> warm;
  private volatile boolean stop, cancel, interrupted;
  // Set when the user taps stop. People tap on their last word, so listening goes on until they
  // have finished it.
  private volatile long finishing;
  private final Runnable tailLimit = () -> {
    if (finishing == 0) return; // A later dictation has begun.
    stop = true;
    stopMic();
  };
  private volatile AudioRecord recorder;
  private volatile Thread jobThread;
  private String pendingState, pendingMessage, pendingNote;
  private boolean running;
  private volatile boolean heardSound, recorderFailed;
  private long generation;
  private static LocalRecognizer cachedModel;
  private static long lastUse;
  private static final long IDLE_MS = 120_000;
  private final Runnable captureWarning = () -> {
    if (stop || recorder == null) return;
    updateNotice("1 minute left");
    Vibrator vibrator = getSystemService(Vibrator.class);
    if (vibrator != null)
      vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 100, 80, 100}, -1));
  };
  private final Runnable captureDeadline = () -> {
    stop = true;
    stopMic();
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
    ProblemLog.add("Service: " + action + (running ? ", session running" : ""));
    if ("INTERRUPT".equals(action)) {
      interrupted = true;
      stop = true;
      stopMic();
      interruptJob();
      if (!running)
        stopSelf();
      return START_NOT_STICKY;
    }
    if ("CANCEL".equals(action)) {
      VoiceAccessibilityService.recordingFinished();
      cancel = true;
      stop = true;
      stopMic();
      interruptJob();
      if (!running)
        stopSelf();
      return START_NOT_STICKY;
    }
    if ("STOP".equals(action)) {
      if (!running)
        stopSelf();
      else if (finishing == 0 && !stop && VoiceController.isRecording()) {
        finishing = SystemClock.elapsedRealtime();
        VoiceController.set("Finishing", "Catching your last words…");
        // Only if the microphone itself has stopped answering.
        VoiceController.MAIN.postDelayed(tailLimit, StopTail.MAX + 500);
      }
      return START_NOT_STICKY;
    }
    if (running)
      return START_NOT_STICKY;
    running = true;
    generation = intent.getLongExtra("generation", -1);
    stop = false;
    finishing = 0;
    cancel = false;
    interrupted = false;
    pendingState = null;
    pendingMessage = null;
    pendingNote = null;
    try {
      if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
          != PackageManager.PERMISSION_GRANTED)
        throw new SecurityException();
      startForeground(NOTICE, notification("Starting microphone…"),
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
      sessions.execute(() -> {
        jobThread = Thread.currentThread();
        try {
          runSession("RETRY".equals(action));
        } finally {
          jobThread = null;
        }
      });
    } catch (RuntimeException e) {
      ProblemLog.add("Microphone start refused: " + e.getClass().getSimpleName());
      VoiceController.guard.cancel();
      VoiceController.set("Start from app",
          "Android refused the microphone. Check Setup in HumType, then tap the mic here.");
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
    TextPostProcessor.Result completedClean = null;
    boolean partial = false;
    warm = null;
    heardSound = retry;
    recorderFailed = false;
    try {
      ModelRepository models = new ModelRepository(this);
      if (!models.isReady())
        throw new IOException("MODEL_NOT_READY");
      if (retry) {
        WavCapture.recover(wav);
      } else {
        try {
          capture(wav, models);
        } catch (IOException loss) {
          ProblemLog.add("Recording stopped early: " + loss.getMessage());
          recorderFailed = true;
          if (cancel || interrupted || !VoiceController.worthKeeping(this)
              || !WavReader.canSalvage(wav, loss.getMessage())) throw loss;
          partial = true;
        } catch (RuntimeException broken) {
          recorderFailed = true;
          throw broken;
        } finally {
          closeMic();
        }
      }
      if (interrupted) {
        return; // The final step reports it.
      }
      if (cancel) {
        if (wav.exists() && !wav.delete())
          throw new IOException("DISCARD_FAILED");
        terminal("Ready", "Recording cancelled.");
        return;
      }
      if (!VoiceController.worthKeeping(this))
        throw new IOException("NO_AUDIO");
      VoiceController.set("Loading model", "The microphone is closed. Getting the speech model ready…");
      updateNotice("Preparing offline transcription…");
      if (warm != null) warm.get();
      Future<String> decode = RECOGNITION.submit(() -> {
        loadModel(models);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        VoiceController.set("Transcribing", "Turning your words into text on this phone…");
        updateNotice("Transcribing offline…");
        long begun = SystemClock.elapsedRealtime();
        try {
          return cachedModel.transcribe(wav);
        } finally {
          lastUse = SystemClock.elapsedRealtime();
          ProblemLog.add("Transcribed " + (wav.length() - 44) / 32 + " ms of audio in "
              + (lastUse - begun) + " ms");
        }
      });
      String text;
      try {
        text = decode.get();
      } catch (InterruptedException cancelled) {
        decode.cancel(true);
        throw cancelled;
      }
      if (interrupted) return;
      if (cancel) {
        if (wav.exists())
          wav.delete();
        terminal("Ready", "Dictation cancelled.");
        return;
      }
      if (text == null || text.isBlank())
        throw new IOException("EMPTY_RESULT");
      completedClean = VoiceController.clean(this, text);
      completedText = text;
      ProblemLog.add("Words: " + count(text) + " recognized, " + count(completedClean.text())
          + " after cleanup");
    } catch (Exception | LinkageError e) {
      if (cancel) {
        if (wav.exists())
          wav.delete();
        terminal("Ready", "Dictation cancelled. Previous transcript kept.");
        return;
      }
      if (interrupted) return;
      fail(wav, e);
    } finally {
      closeMic();
      if (warm != null && !warm.isDone()) warm.cancel(true);
      String result = completedText;
      TextPostProcessor.Result cleaned = completedClean;
      boolean salvaged = partial;
      long completedGeneration = generation;
      String next = pendingState, detail = pendingMessage, note = pendingNote;
      if (result != null)
        VoiceController.MAIN.post(() -> publishResult(result, cleaned, salvaged));
      else
        VoiceController.MAIN.post(() -> {
          if (generation != completedGeneration)
            return;
          finish();
          if (interrupted || VoiceController.keepInterruptedAudio())
            VoiceController.reportInterrupted(this);
          else if (cancel) {
            if (wav.exists())
              wav.delete();
            VoiceController.set("Ready", "Dictation cancelled. Previous transcript kept.");
          } else if (next != null) {
            VoiceController.set(next, detail);
            if (note != null) VoiceAccessibilityService.say(note);
          }
        });
      VoiceController.MAIN.postDelayed(CaptureService::releaseIdleModel, IDLE_MS);
    }
  }
  /** Says what went wrong and what happens to the audio. Nothing here may block the next tap. */
  private void fail(File wav, Throwable e) {
    String kind = String.valueOf(e.getMessage());
    ProblemLog.add("Failed: " + e.getClass().getSimpleName()
        + (kind.matches("[A-Z_]+") ? " " + kind : ""));
    switch (kind) {
      case "MODEL_NOT_READY":
        pendingNote = "Setup needed";
        terminal("Setup needed", "Download the speech model in HumType first.");
        return;
      case "NO_AUDIO":
        pendingNote = "Too short";
        terminal("Ready", "That was too short. Tap once to start and again to stop, or hold the "
            + "mic while you talk.");
        return;
      case "EMPTY_RESULT":
        if (heardSound && wav.length() > 44 + 320_000) break; // Ten seconds of sound is worth a second look.
        // The same model would hear the same nothing again, so there is nothing to retry.
        wav.delete();
        pendingNote = heardSound ? "No words heard" : "No sound heard";
        terminal("Ready", heardSound ? "No words heard. Tap the mic to try again."
            : "The microphone gave no sound. Check that microphone access is on in Android's "
                + "quick settings, then try again.");
        return;
      default:
        break;
    }
    String reason = "MIC_SILENCED".equals(kind) ? "Another app or Android muted the microphone."
        : "MIC_ROUTE".equals(kind) ? "The microphone changed."
        : kind.startsWith("MIC_") || recorderFailed ? "The microphone could not be used."
        : "EMPTY_RESULT".equals(kind) ? "No words were recognized."
        : "The words could not be written.";
    pendingNote = recorderFailed || kind.startsWith("MIC_") ? "Mic problem" : "Didn't work";
    if (VoiceController.worthKeeping(this))
      terminal("Recovery available", reason + " The recording is saved, and the mic still works.");
    else
      terminal("Ready", reason + " Tap the mic to try again.");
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
  private void publishResult(
      String result, TextPostProcessor.Result cleaned, boolean partial) {
    finish();
    VoiceController.publishResult(
        this, generation, result, cleaned, cancel, interrupted, partial);
  }
  private static void loadModel(ModelRepository models) throws IOException {
    if (cachedModel == null) {
      // LocalRecognizer verifies every full SHA-256 before JNI initialization.
      long begun = SystemClock.elapsedRealtime();
      cachedModel = new LocalRecognizer(models.directory());
      lastUse = SystemClock.elapsedRealtime();
      ProblemLog.add("Model loaded in " + (lastUse - begun) + " ms");
    }
  }
  private void capture(File wav, ModelRepository models) throws IOException {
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
    ProblemLog.add("Microphone: " + (preferred == null ? "default" : "type " + preferred.getType()));
    audio.startRecording();
    VoiceController.MAIN.postDelayed(captureWarning, 540_000);
    VoiceController.MAIN.postDelayed(captureDeadline, 600_000);
    warm = RECOGNITION.submit(() -> {
      loadModel(models);
      return null;
    });
    int routeId = -1;
    byte[] buffer = new byte[3200];
    boolean ready = false;
    StopTail tail = new StopTail(SystemClock.elapsedRealtime());
    int quiet = VoiceController.stopAfterQuiet(this);
    try (WavCapture output = new WavCapture(wav, WavCapture.MAX_BYTES)) {
      while (!stop && !cancel && output.bytes() < WavCapture.MAX_BYTES) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED)
          throw new IOException("MIC_PERMISSION_LOST");
        int n = audio.read(buffer, 0, buffer.length, AudioRecord.READ_BLOCKING);
        if (n < 0 && finishing != 0) break; // What was said is already here.
        if (!stop && !cancel && finishing == 0) {
          if (n == AudioRecord.ERROR_DEAD_OBJECT) throw new IOException("MIC_ROUTE");
          AudioRecordingConfiguration configuration = audio.getActiveRecordingConfiguration();
          if (configuration != null && configuration.isClientSilenced())
            throw new IOException("MIC_SILENCED");
          AudioDeviceInfo route = audio.getRoutedDevice();
          if (!stop && routeId != -1 && (route == null || routeId != route.getId()))
            throw new IOException("MIC_ROUTE");
          if (route != null) routeId = route.getId();
          if (n < 0) throw new IOException("MIC_READ");
        }
        if (n > 0) {
          output.append(buffer, n);
          int peak = peak(buffer, n);
          if (peak > 0) heardSound = true;
          VoiceController.level = (float) Math.min(1, Math.sqrt(peak / 12000.0));
          long now = SystemClock.elapsedRealtime(), tap = finishing;
          tail.heard(peak, now);
          if (tap != 0 && tail.done(tap, now)) {
            ProblemLog.add("Listened " + (now - tap) + " ms after stop, last sound "
                + Math.max(0, tail.lastVoice() - tap) + " ms after it");
            break;
          }
          if (tap == 0 && quiet > 0 && tail.wentQuiet(quiet * 1000L, now)) {
            ProblemLog.add("Stopped by itself after " + quiet + " quiet seconds");
            break;
          }
          if (!ready && !stop && tap == 0) {
            ready = true;
            ProblemLog.add("First sound from the microphone");
            VoiceController.set("Listening", quiet > 0
                ? "Stops by itself when you have been quiet for " + quiet + " seconds."
                : "Tap to stop, or let go if you are holding.");
            updateNotice("Listening — tap Stop when finished");
          }
        }
      }
      ProblemLog.add("Recorded " + output.bytes() / 32 + " ms, loudest " + tail.loudest() + " of 32767");
    } finally {
      VoiceController.level = 0;
    }
  }
  private static int count(String text) {
    return text.isBlank() ? 0 : text.strip().split("\\s+").length;
  }
  private static int peak(byte[] pcm, int count) {
    int peak = 0;
    for (int i = 0; i + 1 < count; i += 2)
      peak = Math.max(peak, Math.abs((pcm[i] & 255) | (pcm[i + 1] << 8)));
    return peak;
  }
  // Unblock read on Stop, but release only after the capture thread leaves the read loop.
  private synchronized void stopMic() {
    VoiceController.MAIN.removeCallbacks(captureWarning);
    VoiceController.MAIN.removeCallbacks(captureDeadline);
    VoiceController.MAIN.removeCallbacks(tailLimit);
    AudioRecord a = recorder;
    if (a != null) {
      try {
        a.stop();
      } catch (IllegalStateException ignored) {
      }
    }
  }
  private synchronized void closeMic() {
    if (recorder == null) return;
    stopMic();
    recorder.release();
    recorder = null;
    VoiceController.microphoneClosed(generation);
    VoiceController.MAIN.post(VoiceAccessibilityService::recordingFinished);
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
        .setContentTitle("HumType")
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
    RECOGNITION.execute(() -> releaseModel(true));
  }
  public static void releaseIdleModel() {
    RECOGNITION.execute(() -> releaseModel(false));
  }
  private static void releaseModel(boolean trim) {
    if (VoiceController.busy() || cachedModel == null) return;
    long remaining = IDLE_MS - (SystemClock.elapsedRealtime() - lastUse);
    if (!trim && remaining > 0) {
      VoiceController.MAIN.postDelayed(CaptureService::releaseIdleModel, remaining);
      return;
    }
    cachedModel.close();
    cachedModel = null;
  }
  @Override
  public void onDestroy() {
    if (running) {
      interrupted = true;
      VoiceController.guard.cancel();
      interruptJob();
    }
    stop = true;
    stopMic();
    sessions.shutdown();
    super.onDestroy();
  }
  @Override
  public IBinder onBind(Intent i) {
    return null;
  }
}
