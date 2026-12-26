package com.murdawkmedia.humtype.asr;

import java.net.URI;
import java.util.HashSet;
import java.util.Set;

/** Immutable content pins; URLs are never selected from an audio file or remote manifest. */
final class ModelManifest {
    static final String REVISION = "2bda32ec70b097a55adaa07d9a7173915b43cc78";
    private static final String BASE = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/" + REVISION + "/";
    static final ModelManifest PARAKEET = new ModelManifest("parakeet-v3-int8-" + REVISION, REVISION, new Asset[]{
        new Asset("decoder.int8.onnx", BASE + "decoder.int8.onnx", 11845275L, "179e50c43d1a9de79c8a24149a2f9bac6eb5981823f2a2ed88d655b24248db4e"),
        new Asset("encoder.int8.onnx", BASE + "encoder.int8.onnx", 652184281L, "acfc2b4456377e15d04f0243af540b7fe7c992f8d898d751cf134c3a55fd2247"),
        new Asset("joiner.int8.onnx", BASE + "joiner.int8.onnx", 6355277L, "3164c13fc2821009440d20fcb5fdc78bff28b4db2f8d0f0b329101719c0948b3"),
        new Asset("tokens.txt", BASE + "tokens.txt", 93939L, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d")
    });

    static final class Asset {
        final String name;
        final String url;
        final long size;
        final String sha256;
        Asset(String name, String url, long size, String sha256) {
            if (name == null || !name.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,99}") || name.contains("..")) throw new IllegalArgumentException("Invalid model filename");
            URI uri;
            try { uri = URI.create(url); } catch (RuntimeException e) { throw new IllegalArgumentException("Invalid model URL", e); }
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) throw new IllegalArgumentException("Model URL must use HTTPS");
            if (size < 1 || size > 1024L * 1024 * 1024 || sha256 == null || !sha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid model content pin");
            this.name = name; this.url = url; this.size = size; this.sha256 = sha256;
        }
    }

    final String id;
    final String revision;
    final Asset[] assets;
    ModelManifest(String id, String revision, Asset[] assets) {
        if (id == null || !id.matches("[a-zA-Z0-9_-]{1,100}") || revision == null || !revision.matches("[a-zA-Z0-9_-]{1,100}") || assets == null || assets.length < 1 || assets.length > 16) throw new IllegalArgumentException("Invalid model manifest");
        Set<String> names = new HashSet<>();
        for (Asset asset : assets) if (asset == null || !names.add(asset.name)) throw new IllegalArgumentException("Duplicate model filename");
        this.id = id; this.revision = revision; this.assets = assets.clone();
    }
    long totalBytes() { long total = 0; for (Asset a : assets) total += a.size; return total; }
    String marker() {
        StringBuilder out = new StringBuilder("local-voice-model-v1\n").append(id).append('\n').append(revision).append('\n');
        for (Asset a : assets) out.append(a.name).append(' ').append(a.size).append(' ').append(a.sha256).append('\n');
        return out.toString();
    }
}
