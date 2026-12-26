package com.murdawkmedia.humtype.asr;

import android.os.Looper;
import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig;
import com.murdawkmedia.humtype.ProblemLog;
import java.io.File;
import java.io.IOException;

/** CPU-only, non-streaming Parakeet. One native stream per bounded audio chunk. */
public final class LocalRecognizer implements AutoCloseable {
    private OfflineRecognizer recognizer;
    public LocalRecognizer(File modelDir) throws IOException {
        requireWorker();
        if (modelDir == null || !ModelManifest.PARAKEET.id.equals(modelDir.getName())) throw new IOException("Unexpected offline model directory");
        File parent = modelDir.getAbsoluteFile().getParentFile();
        // All four full hashes are verified before initializing any native model code.
        new ModelStore(parent, ModelManifest.PARAKEET, new HttpsModelDownloader(), parent::getUsableSpace).verify();
        OfflineTransducerModelConfig transducer = new OfflineTransducerModelConfig();
        transducer.setEncoder(new File(modelDir, "encoder.int8.onnx").getAbsolutePath());
        transducer.setDecoder(new File(modelDir, "decoder.int8.onnx").getAbsolutePath());
        transducer.setJoiner(new File(modelDir, "joiner.int8.onnx").getAbsolutePath());
        OfflineModelConfig model = new OfflineModelConfig();
        model.setTransducer(transducer);
        model.setTokens(new File(modelDir, "tokens.txt").getAbsolutePath());
        model.setModelType("nemo_transducer");
        model.setProvider("cpu");
        model.setNumThreads(2);
        model.setDebug(false);
        FeatureConfig features = new FeatureConfig();
        features.setSampleRate(WavReader.SAMPLE_RATE);
        features.setFeatureDim(128); // Also read from the pinned NeMo encoder metadata by sherpa-onnx.
        features.setDither(0);
        OfflineRecognizerConfig config = new OfflineRecognizerConfig();
        config.setFeatConfig(features);
        config.setModelConfig(model);
        config.setDecodingMethod("greedy_search");
        try { recognizer = new OfflineRecognizer(null, config); }
        catch (RuntimeException failure) { throw new IOException("Cannot initialize the offline speech model", failure); }
    }

    public synchronized String transcribe(File wav) throws IOException {
        requireWorker();
        if (recognizer == null) throw new IOException("Offline recognizer is closed");
        return TranscriptAssembler.transcribe(wav, this::decode);
    }
    private String decode(float[] samples) throws IOException {
        samples = NativeInput.prepare(samples);
        OfflineStream stream = null;
        try {
            stream = recognizer.createStream();
            stream.acceptWaveform(samples, WavReader.SAMPLE_RATE);
            recognizer.decode(stream);
            OfflineRecognizerResult result = recognizer.getResult(stream);
            float[] times = result.getTimestamps();
            ProblemLog.add("Read " + samples.length / 16 + " ms, last word near "
                + (times.length == 0 ? "none" : Math.round(times[times.length - 1] * 1000) + " ms"));
            return result.getText();
        } catch (RuntimeException failure) {
            throw new IOException("Offline speech recognition failed", failure);
        } finally { if (stream != null) stream.release(); }
    }
    /** Native decode cannot be interrupted mid-chunk; cancellation is checked at each boundary. */
    @Override public synchronized void close() {
        if (recognizer != null) { recognizer.release(); recognizer = null; }
    }
    private static void requireWorker() {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IllegalStateException("Run model verification and recognition on a worker thread");
    }
}
