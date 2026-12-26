package com.murdawkmedia.humtype.asr;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Small fake network assets exercise real installer I/O; no model/audio downloads. */
public final class ModelStoreTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("generated-model-").toFile();
        try {
            byte[] encoder = {1, 2, 3, 4};
            byte[] tokens = {5, 6};
            ModelManifest manifest = new ModelManifest("test-model", "revision-a", new ModelManifest.Asset[]{
                    asset("encoder.onnx", encoder), asset("tokens.txt", tokens)});
            Map<String, byte[]> assets = new HashMap<>(); assets.put("encoder.onnx", encoder); assets.put("tokens.txt", tokens);
            int[] requests = {0};
            ModelStore.Downloader good = a -> { requests[0]++; return source(assets.get(a.name), a.size); };
            ModelStore store = new ModelStore(root, manifest, good, () -> Long.MAX_VALUE);
            check(!store.isReady(), "missing model rejected");
            List<Long> progress = new ArrayList<>();
            store.download((done, total) -> { check(total == 6, "manifest total progress"); progress.add(done); });
            check(store.isReady(), "verified install ready"); store.verify();
            check(progress.get(progress.size() - 1) == 6, "complete progress");
            for (int i = 1; i < progress.size(); i++) check(progress.get(i) >= progress.get(i - 1), "progress monotonic");
            check(requests[0] == 2, "serial download count");
            store.download((done, total) -> {}); check(requests[0] == 2, "valid model preserved and not downloaded");
            File encoderFile = new File(store.directory(), "encoder.onnx");
            Files.write(encoderFile.toPath(), new byte[]{1, 2, 3, 9});
            check(store.isReady(), "cheap readiness checks size rather than full hashes");
            expectIO(store::verify, "same-size corruption before native load");
            ModelStore broken = new ModelStore(root, manifest, a -> source(new byte[]{1}, -1), () -> Long.MAX_VALUE);
            expectIO(() -> broken.download((done, total) -> {}), "short download");
            check(encoderFile.length() == 4, "failed repair preserves existing directory");
            noStaging(root);
            store.download((done, total) -> {}); store.verify();
            check(Arrays.equals(Files.readAllBytes(encoderFile.toPath()), encoder), "repair only after all verified");
            File failures = new File(root, "failures");
            ModelStore wrongHash = new ModelStore(failures, manifest, a -> source(new byte[(int) a.size], a.size), () -> Long.MAX_VALUE);
            expectIO(() -> wrongHash.download((done, total) -> {}), "hash mismatch"); check(!wrongHash.isReady(), "no ready marker on hash failure"); noStaging(failures);
            ModelStore oversized = new ModelStore(failures, manifest, a -> source(new byte[(int) a.size + 1], -1), () -> Long.MAX_VALUE);
            expectIO(() -> oversized.download((done, total) -> {}), "oversized unknown-length body"); noStaging(failures);
            ModelStore wrongLength = new ModelStore(failures, manifest, a -> source(assets.get(a.name), a.size + 1), () -> Long.MAX_VALUE);
            expectIO(() -> wrongLength.download((done, total) -> {}), "wrong content length"); noStaging(failures);
            ModelStore noSpace = new ModelStore(failures, manifest, good, () -> 5);
            int before = requests[0]; expectIO(() -> noSpace.download((done, total) -> {}), "capacity floor");
            check(requests[0] == before, "capacity checked before network"); noStaging(failures);
            File edgeRoot = new File(root, "capacity-edge");
            ModelStore belowEdge = new ModelStore(edgeRoot, manifest, good, () -> 64L * 1024 * 1024 + 5);
            expectIO(() -> belowEdge.download((done, total) -> {}), "capacity boundary below reserve");
            ModelStore atEdge = new ModelStore(edgeRoot, manifest, good, () -> 64L * 1024 * 1024 + 6);
            atEdge.download((done, total) -> {}); check(atEdge.isReady(), "capacity boundary exactly sufficient");
            int[] closed = {0};
            ModelStore interruptedNetwork = new ModelStore(failures, manifest, a -> new ModelStore.Source() {
                public long length() { return a.size; }
                public InputStream stream() { return new InputStream() { public int read() throws IOException { throw new IOException("generated socket failure"); } }; }
                public void close() { closed[0]++; }
            }, () -> Long.MAX_VALUE);
            expectIO(() -> interruptedNetwork.download((done, total) -> {}), "network exception");
            check(closed[0] == 1, "failed network source closed"); noStaging(failures);
            File unknownRoot = new File(root, "unknown-length");
            ModelStore unknownLength = new ModelStore(unknownRoot, manifest, a -> source(assets.get(a.name), -1), () -> Long.MAX_VALUE);
            unknownLength.download((done, total) -> {}); check(unknownLength.isReady(), "bounded unknown-length success");
            ModelStore cancelled = new ModelStore(failures, manifest, good, () -> Long.MAX_VALUE);
            Thread.currentThread().interrupt();
            try { expectIO(() -> cancelled.download((done, total) -> {}), "cancelled install"); }
            finally { Thread.interrupted(); }
            check(!cancelled.isReady(), "cancelled install not published"); noStaging(failures);
            try (FileChannel channel = FileChannel.open(new File(root, ".test-model.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock ignored = channel.lock()) {
                expectIO(() -> store.download((done, total) -> {}), "concurrent installer");
            }
            File outside = new File(root, "outside"); outside.mkdir();
            File parentLink = new File(root, "parent-link");
            Files.createSymbolicLink(parentLink.toPath(), outside.toPath());
            ModelStore linkedParent = new ModelStore(parentLink, manifest, good, () -> Long.MAX_VALUE);
            expectIO(() -> linkedParent.download((done, total) -> {}), "symlink parent install");
            check(!new File(outside, manifest.id).exists(), "symlink parent never activates outside model root");
            check(!new File(outside, ".test-model.lock").exists(), "symlink parent rejected before lock creation");
            ModelStore directOutside = new ModelStore(outside, manifest, good, () -> Long.MAX_VALUE);
            directOutside.download((done, total) -> {});
            check(!linkedParent.isReady(), "symlink parent not ready even with valid linked assets");
            expectIO(linkedParent::verify, "symlink parent verification");
            File linkedRoot = new File(root, "linked"); linkedRoot.mkdir();
            Files.createSymbolicLink(new File(linkedRoot, "test-model").toPath(), outside.toPath());
            ModelStore linked = new ModelStore(linkedRoot, manifest, good, () -> Long.MAX_VALUE);
            check(!linked.isReady(), "symlink model not ready"); expectIO(linked::verify, "model path escape");
            expectInvalid(() -> asset("../encoder.onnx", encoder), "traversal filename");
            expectInvalid(() -> asset("a/b", encoder), "nested filename");
            expectInvalid(() -> new ModelManifest.Asset("bad.onnx", "http://example.org/model", 1, sha(new byte[]{0})), "plain HTTP");
            expectInvalid(() -> new ModelManifest.Asset("bad.onnx", "https://example.org/model", 1, "0000"), "unpinned hash");
            expectInvalid(() -> new ModelManifest("../elsewhere", "revision-a", new ModelManifest.Asset[]{asset("a", encoder)}), "manifest path escape");
            check(ModelManifest.PARAKEET.totalBytes() == 670478772L, "production manifest total");
            check(ModelManifest.PARAKEET.assets.length == 4, "all model assets pinned");
            check(HttpsModelDownloader.isAllowedRedirect("https://huggingface.co/a", "https://cdn-lfs.hf.co/b"), "HTTPS CDN redirect");
            check(!HttpsModelDownloader.isAllowedRedirect("https://huggingface.co/a", "http://cdn-lfs.hf.co/b"), "redirect downgrade rejected");
            check(!HttpsModelDownloader.isAllowedRedirect("https://huggingface.co/a", "file:///tmp/model"), "redirect file rejected");
            System.out.println("ModelStoreTest: PASS (" + checks + " checks; install, hash, size, capacity, cancellation, locks, path bounds, HTTPS)");
        } finally { delete(root.toPath()); }
    }
    private static ModelManifest.Asset asset(String name, byte[] bytes) throws Exception { return new ModelManifest.Asset(name, "https://example.org/" + name, bytes.length, sha(bytes)); }
    private static String sha(byte[] bytes) throws Exception { StringBuilder out = new StringBuilder(); for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) out.append(String.format(Locale.ROOT, "%02x", b & 255)); return out.toString(); }
    private static ModelStore.Source source(byte[] bytes, long size) { return new ModelStore.Source() {
        final InputStream stream = new ByteArrayInputStream(bytes);
        public long length() { return size; }
        public InputStream stream() { return stream; }
        public void close() throws IOException { stream.close(); }
    }; }
    private static void noStaging(File parent) { File[] files = parent.listFiles(); if (files != null) for (File f : files) check(!f.getName().startsWith(".install-"), "staging cleaned"); }
    private static void delete(Path path) throws IOException { if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) try (DirectoryStream<Path> ds = Files.newDirectoryStream(path)) { for (Path child : ds) delete(child); } Files.deleteIfExists(path); }
    private static void check(boolean yes, String message) { checks++; if (!yes) throw new AssertionError(message); }
    interface Action { void run() throws Exception; }
    private static void expectIO(Action a, String why) throws Exception { try { a.run(); } catch (IOException e) { checks++; return; } throw new AssertionError("accepted " + why); }
    private static void expectInvalid(Action a, String why) throws Exception { try { a.run(); } catch (IllegalArgumentException e) { checks++; return; } throw new AssertionError("accepted " + why); }
}
