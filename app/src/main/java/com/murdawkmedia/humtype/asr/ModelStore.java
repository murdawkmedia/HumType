package com.murdawkmedia.humtype.asr;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** One installer, private same-volume staging, exact lengths and hashes, ready marker last. */
final class ModelStore {
    interface Progress { void update(long done, long total); }
    interface Downloader { Source open(ModelManifest.Asset asset) throws IOException; }
    interface Space { long usable(); }
    interface Source extends AutoCloseable {
        long length();
        InputStream stream() throws IOException;
        @Override void close() throws IOException;
    }
    private static final long RESERVE_BYTES = 64L * 1024 * 1024;
    private static final long INSTALL_LIMIT_NANOS = TimeUnit.MINUTES.toNanos(45);
    private final File parent;
    private final ModelManifest manifest;
    private final Downloader downloader;
    private final Space space;

    ModelStore(File parent, ModelManifest manifest, Downloader downloader, Space space) {
        this.parent = parent; this.manifest = manifest; this.downloader = downloader; this.space = space;
    }
    File directory() { return new File(parent, manifest.id); }

    boolean isReady() {
        try { return ready(directory()); } catch (IOException | SecurityException e) { return false; }
    }
    private boolean ready(File dir) throws IOException {
        checkDirectory(dir);
        if (!dir.isDirectory()) return false;
        File marker = child(dir, ".ready");
        byte[] expected = manifest.marker().getBytes(StandardCharsets.UTF_8);
        if (!marker.isFile() || marker.length() != expected.length) return false;
        try (InputStream in = new FileInputStream(marker)) {
            for (byte b : expected) if (in.read() != (b & 255)) return false;
            if (in.read() != -1) return false;
        }
        for (ModelManifest.Asset asset : manifest.assets) {
            File path = child(dir, asset.name);
            if (!path.isFile() || path.length() != asset.size) return false;
        }
        return true;
    }
    void verify() throws IOException { verify(directory(), true); }
    private void verify(File dir, boolean requireMarker) throws IOException {
        checkDirectory(dir);
        if (!dir.isDirectory() || (requireMarker && !ready(dir))) throw new IOException("Model setup is incomplete");
        for (ModelManifest.Asset asset : manifest.assets) {
            File file = child(dir, asset.name);
            if (!file.isFile() || file.length() != asset.size) throw new IOException("Model file size verification failed");
            MessageDigest digest = sha256();
            long count = 0;
            byte[] buffer = new byte[65536];
            try (InputStream in = new FileInputStream(file)) {
                int n;
                while ((n = in.read(buffer)) != -1) {
                    interrupted();
                    count += n;
                    if (count > asset.size) throw new IOException("Model file changed during verification");
                    digest.update(buffer, 0, n);
                }
            }
            if (count != asset.size || !hex(digest.digest()).equals(asset.sha256)) throw new IOException("Model checksum verification failed; run explicit setup again");
        }
    }

    void download(Progress progress) throws IOException {
        interrupted();
        checkParent();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create private model directory");
        checkParent();
        File lockPath = new File(parent, "." + manifest.id + ".lock");
        if (Files.isSymbolicLink(lockPath.toPath())) throw new IOException("Invalid model lock path");
        try (FileChannel channel = FileChannel.open(lockPath.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            FileLock lock;
            try { lock = channel.tryLock(); } catch (OverlappingFileLockException e) { throw new IOException("Model setup is already running", e); }
            if (lock == null) throw new IOException("Model setup is already running");
            try (FileLock ignored = lock) { install(progress); }
        }
    }
    private void install(Progress progress) throws IOException {
        checkDirectory(directory());
        if (isReady()) {
            try { verify(); progress.update(manifest.totalBytes(), manifest.totalBytes()); return; }
            catch (InterruptedIOException e) { throw e; }
            catch (IOException damaged) { /* Explicit setup may repair damaged assets, after staging verifies. */ }
        }
        if (space.usable() < manifest.totalBytes() + RESERVE_BYTES) throw new IOException("Not enough free storage for model setup");
        File staging = new File(parent, ".install-" + manifest.id + "-" + UUID.randomUUID());
        if (!staging.mkdir()) throw new IOException("Cannot create model staging directory");
        long start = System.nanoTime();
        long done = 0;
        try {
            progress.update(0, manifest.totalBytes());
            for (ModelManifest.Asset asset : manifest.assets) {
                checkTime(start);
                File target = child(staging, asset.name);
                MessageDigest digest = sha256();
                long count = 0;
                try (Source source = downloader.open(asset)) {
                    if (source.length() != -1 && source.length() != asset.size) throw new IOException("Unexpected model download length");
                    try (InputStream in = source.stream(); FileOutputStream out = new FileOutputStream(target)) {
                        byte[] buffer = new byte[65536];
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            checkTime(start);
                            if (n == 0) continue;
                            if (n > asset.size - count) throw new IOException("Model download exceeds its pinned size");
                            out.write(buffer, 0, n); digest.update(buffer, 0, n); count += n;
                            progress.update(done + count, manifest.totalBytes());
                        }
                        if (count != asset.size || !hex(digest.digest()).equals(asset.sha256)) throw new IOException("Model download verification failed");
                        out.getFD().sync();
                    }
                }
                done += count;
            }
            checkTime(start);
            verify(staging, false);
            File markerTmp = child(staging, ".ready.tmp");
            try (FileOutputStream out = new FileOutputStream(markerTmp)) {
                out.write(manifest.marker().getBytes(StandardCharsets.UTF_8)); out.getFD().sync();
            }
            Files.move(markerTmp.toPath(), child(staging, ".ready").toPath(), StandardCopyOption.ATOMIC_MOVE);
            File previous = new File(parent, ".previous-" + manifest.id + "-" + UUID.randomUUID());
            boolean hadPrevious = directory().exists();
            if (hadPrevious) Files.move(directory().toPath(), previous.toPath(), StandardCopyOption.ATOMIC_MOVE);
            try { Files.move(staging.toPath(), directory().toPath(), StandardCopyOption.ATOMIC_MOVE); }
            catch (IOException failure) {
                if (hadPrevious) {
                    try { Files.move(previous.toPath(), directory().toPath(), StandardCopyOption.ATOMIC_MOVE); }
                    catch (IOException restore) { failure.addSuppressed(restore); }
                }
                throw failure;
            }
            if (hadPrevious) deleteTree(previous);
            progress.update(done, manifest.totalBytes());
        } finally { deleteTree(staging); }
    }

    private File child(File dir, String name) throws IOException {
        File file = new File(dir, name);
        if (!file.getCanonicalFile().equals(new File(dir.getCanonicalFile(), name)) || Files.isSymbolicLink(file.toPath())) throw new IOException("Model path leaves its private directory");
        return file;
    }
    private void checkParent() throws IOException {
        if (Files.isSymbolicLink(parent.toPath().toAbsolutePath().normalize())) throw new IOException("Invalid model parent directory");
    }
    private void checkDirectory(File dir) throws IOException {
        checkParent();
        if (!dir.getCanonicalFile().equals(new File(parent.getCanonicalFile(), dir.getName())) || Files.isSymbolicLink(dir.toPath())) throw new IOException("Invalid model directory");
    }
    private static void checkTime(long start) throws IOException {
        interrupted();
        if (System.nanoTime() - start > INSTALL_LIMIT_NANOS) throw new IOException("Model setup exceeded its time limit");
    }
    private static void interrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Model setup cancelled");
    }
    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) { out[i * 2] = digits[(bytes[i] & 255) >>> 4]; out[i * 2 + 1] = digits[bytes[i] & 15]; }
        return new String(out);
    }
    private static void deleteTree(File root) throws IOException {
        Path path = root.toPath();
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                for (Path child : children) deleteTree(child.toFile());
            }
        }
        Files.deleteIfExists(path);
    }
}
