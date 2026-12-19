package com.murphy.localvoice.core;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Binds one recognition generation to its initial, fully observable editor.
 * Feed every relevant focus/session/text/selection observation, including loss of visibility.
 * An observed change latches until an explicit new bind; returning to the old editor is unsafe.
 */
public final class DestinationGuard {
    /**
     * No editor text is retained. Unknown identity/selection uses null, -1 or sessionId zero.
     * observable attests that all safety state, including composition, is known to the caller.
     * sessionId must change when the input connection or focus session is replaced.
     */
    public static final class Snapshot {
        public final String packageName;
        public final AppCategory category;
        public final int windowId;
        public final String viewId;
        public final long sessionId;
        public final String textFingerprint;
        public final int selectionStart;
        public final int selectionEnd;
        public final boolean protectedField;
        public final boolean composing;
        public final boolean observable;
        public final boolean multiLine;

        public Snapshot(String packageName, int windowId, String viewId, long sessionId,
                String textFingerprint, int selectionStart, int selectionEnd,
                boolean protectedField, boolean composing, boolean observable) {
            this(packageName, windowId, viewId, sessionId, textFingerprint, selectionStart,
                    selectionEnd, protectedField, composing, observable, false);
        }

        public Snapshot(String packageName, int windowId, String viewId, long sessionId,
                String textFingerprint, int selectionStart, int selectionEnd,
                boolean protectedField, boolean composing, boolean observable, boolean multiLine) {
            this.multiLine = multiLine;
            this.packageName = packageName;
            this.category = AppStyleClassifier.classify(packageName);
            this.windowId = windowId;
            this.viewId = viewId;
            this.sessionId = sessionId;
            this.textFingerprint = isFingerprint(textFingerprint) ? textFingerprint : null;
            this.selectionStart = selectionStart;
            this.selectionEnd = selectionEnd;
            this.protectedField = protectedField || category == AppCategory.SENSITIVE;
            this.composing = composing;
            this.observable = observable;
        }
    }

    public static final class CommitToken {
        public final long generation;
        public final Snapshot target;

        private CommitToken(long generation, Snapshot target) {
            this.generation = generation;
            this.target = target;
        }
    }

    private long generation;
    private Snapshot initialTarget;
    private boolean active;
    private boolean invalidated;
    private boolean commitClaimed;

    /**
     * SHA-256 of exact UTF-16BE code units, without a BOM or surrogate replacement.
     * This deliberately differs from SHA-256 of UTF-8 text. Never log the returned private hash.
     */
    public static String fingerprint(CharSequence text) {
        if (text == null) return null;
        try {
            MessageDigest hasher = MessageDigest.getInstance("SHA-256");
            String value = text.toString();
            for (int i = 0; i < value.length(); i++) {
                char codeUnit = value.charAt(i);
                hasher.update((byte) (codeUnit >>> 8));
                hasher.update((byte) codeUnit);
            }
            byte[] digest = hasher.digest();
            char[] hex = new char[digest.length * 2];
            char[] alphabet = "0123456789abcdef".toCharArray();
            for (int i = 0; i < digest.length; i++) {
                int octet = digest[i] & 0xff;
                hex[i * 2] = alphabet[octet >>> 4];
                hex[i * 2 + 1] = alphabet[octet & 0xf];
            }
            return new String(hex);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("Required SHA-256 digest unavailable", unavailable);
        }
    }

    public static boolean eligible(Snapshot snapshot) {
        return snapshot != null && snapshot.packageName != null && !snapshot.packageName.isEmpty()
                && snapshot.windowId >= 0 && snapshot.viewId != null && !snapshot.viewId.isEmpty()
                && snapshot.sessionId > 0 && isFingerprint(snapshot.textFingerprint)
                && snapshot.selectionStart >= 0 && snapshot.selectionEnd >= 0
                && !snapshot.protectedField && !snapshot.composing && snapshot.observable;
    }

    /** Begin a new explicit recording or explicit insertion action, never an automatic retry. */
    public synchronized long bind(Snapshot snapshot) {
        generation++;
        initialTarget = snapshot;
        active = true;
        invalidated = !eligible(snapshot);
        commitClaimed = false;
        return generation;
    }

    public synchronized boolean observe(Snapshot snapshot) {
        if (!active || invalidated) return false;
        if (!eligible(snapshot) || !sameDestination(initialTarget, snapshot)) invalidated = true;
        return !invalidated;
    }

    /** An edited result draft disqualifies automatic insertion of the original recognition. */
    public synchronized void draftChanged() { invalidated = true; }

    public synchronized void cancel() {
        active = false;
        invalidated = true;
    }

    /** Destination invalidation still permits preserving the result; cancellation does not. */
    public synchronized boolean acceptsResult(long generation) {
        return active && this.generation == generation;
    }

    /**
     * Call immediately before one synchronous platform commit, on the editor observation thread.
     * A nonnull token spends this binding's sole attempt before any platform side effect.
     * Never retry after a void/uncertain commit, and never reuse a returned token for another call.
     * Stale recognition callbacks cannot observe or invalidate a newer generation's destination.
     */
    public synchronized CommitToken claimCommit(long generation, Snapshot current) {
        if (!acceptsResult(generation) || commitClaimed || !observe(current)) return null;
        commitClaimed = true;
        return new CommitToken(generation, initialTarget);
    }

    public synchronized Snapshot target() { return initialTarget; }

    private static boolean sameDestination(Snapshot first, Snapshot second) {
        return first.packageName.equals(second.packageName) && first.windowId == second.windowId
                && first.viewId.equals(second.viewId) && first.sessionId == second.sessionId
                && first.textFingerprint.equals(second.textFingerprint)
                && first.selectionStart == second.selectionStart
                && first.selectionEnd == second.selectionEnd
                && first.multiLine == second.multiLine;
    }

    private static boolean isFingerprint(String value) {
        if (value == null || value.length() != 64) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }
}
