package com.murdawkmedia.humtype.core;

/**
 * Binds one dictation to the field it started in, and allows one insertion there.
 * The words go in at the cursor, so typing, a moved cursor, a half-typed word or text the app
 * does not expose never block it. Moving to another field, window or app does.
 */
public final class DestinationGuard {
    /** Describes a field without any of its text. */
    public static final class Snapshot {
        public final String packageName;
        public final AppCategory category;
        public final int windowId;
        /** Identity of the focused view. Some apps rebuild the view while it stays in use. */
        public final String viewId;
        /** Identity of the keyboard connection. Some apps restart it while the view stays. */
        public final long sessionId;
        public final boolean protectedField;
        public final boolean multiLine;

        public Snapshot(String packageName, int windowId, String viewId, long sessionId,
                boolean protectedField, boolean multiLine) {
            this.packageName = packageName;
            this.category = AppStyleClassifier.classify(packageName);
            this.windowId = windowId;
            this.viewId = viewId;
            this.sessionId = sessionId;
            this.protectedField = protectedField || category == AppCategory.SENSITIVE;
            this.multiLine = multiLine;
        }
    }

    private long generation;
    private Snapshot initialTarget;
    private boolean active;
    private boolean spent;

    public static boolean eligible(Snapshot snapshot) {
        return snapshot != null && snapshot.packageName != null && !snapshot.packageName.isEmpty()
                && snapshot.windowId >= 0 && snapshot.viewId != null && !snapshot.viewId.isEmpty()
                && snapshot.sessionId > 0 && !snapshot.protectedField;
    }

    /** Begin a new explicit recording or explicit insertion action, never an automatic retry. */
    public synchronized long bind(Snapshot snapshot) {
        generation++;
        initialTarget = snapshot;
        active = true;
        spent = false;
        return generation;
    }

    /** Keep the result but require an explicit Insert, for example after partial speech. */
    public synchronized void requireExplicitInsert() { spent = true; }

    public synchronized void cancel() {
        active = false;
        spent = true;
    }

    /** A changed destination still permits preserving the result; cancellation does not. */
    public synchronized boolean acceptsResult(long generation) {
        return active && this.generation == generation;
    }

    /**
     * Call immediately before one platform commit. True spends this binding's sole attempt, so an
     * uncertain commit is never repeated. False leaves it unspent and changes nothing.
     */
    public synchronized boolean claimCommit(long generation, Snapshot current) {
        if (!acceptsResult(generation) || spent || !eligible(initialTarget) || !eligible(current)
                || !sameField(initialTarget, current)) return false;
        spent = true;
        return true;
    }

    public synchronized Snapshot target() { return initialTarget; }

    private static boolean sameField(Snapshot first, Snapshot second) {
        return first.packageName.equals(second.packageName) && first.windowId == second.windowId
                && (first.viewId.equals(second.viewId) || first.sessionId == second.sessionId);
    }
}
