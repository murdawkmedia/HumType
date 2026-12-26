package com.murdawkmedia.humtype.asr;

import android.content.Context;
import java.io.File;

/** Only explicit setup calls download; inference never fetches assets. */
public final class ModelRepository {
    @FunctionalInterface public interface Progress { void update(long done, long total); }
    private final ModelStore store;
    public ModelRepository(Context context) {
        File parent = new File(context.getApplicationContext().getNoBackupFilesDir(), "asr-models");
        store = new ModelStore(parent, ModelManifest.PARAKEET, new HttpsModelDownloader(), parent::getUsableSpace);
    }
    /** Cheap UI check: marker and file sizes. LocalRecognizer hashes before native loading. */
    public boolean isReady() { return store.isReady(); }
    public File directory() { return store.directory(); }
    /** Call on a worker. Network setup can take minutes and is never automatic. */
    public void download(Progress progress) throws Exception { store.download(progress::update); }
}
