package com.murphy.localvoice.core;

/**
 * Pure pointer gesture interpretation; the controller owns actual recording state.
 * Use a monotonic millisecond clock and schedule onTime at the hold threshold.
 * START/STOP/CANCEL are requests; they do not assert microphone state.
 */
public final class GestureMachine {
    public enum Action { NONE, START, STOP, CANCEL }

    public static final class Event {
        public final Action action;
        public final DestinationGuard.Snapshot target;

        private Event(Action action, DestinationGuard.Snapshot target) {
            this.action = action;
            this.target = target;
        }
    }

    private static final Event NONE = new Event(Action.NONE, null);
    private final long holdThresholdMillis;
    private final double dragSlopSquared;
    private boolean down;
    private boolean alreadyRecording;
    private boolean holdStarted;
    private boolean dragged;
    private long downTime;
    private float downX;
    private float downY;
    private DestinationGuard.Snapshot initialTarget;

    public GestureMachine(long holdThresholdMillis, float dragSlop) {
        if (holdThresholdMillis <= 0 || !Float.isFinite(dragSlop) || dragSlop < 0) {
            throw new IllegalArgumentException("Invalid gesture thresholds");
        }
        this.holdThresholdMillis = holdThresholdMillis;
        this.dragSlopSquared = (double) dragSlop * dragSlop;
    }

    /** Capture the editor at pointer down; never substitute an editor at START or release. */
    public synchronized Event onDown(long time, float x, float y, boolean alreadyRecording,
            DestinationGuard.Snapshot target) {
        if (down || time < 0 || !Float.isFinite(x) || !Float.isFinite(y)) return NONE;
        down = true;
        downTime = time;
        downX = x;
        downY = y;
        this.alreadyRecording = alreadyRecording;
        holdStarted = false;
        dragged = false;
        initialTarget = target;
        return NONE;
    }
    public synchronized Event onMove(long time, float x, float y) {
        if (!down) return NONE;
        if (time < downTime || !Float.isFinite(x) || !Float.isFinite(y)) return onCancel();
        if (dragged) return NONE;
        double dx = (double) x - downX;
        double dy = (double) y - downY;
        if (dx * dx + dy * dy > dragSlopSquared) {
            dragged = true;
            if (holdStarted) {
                holdStarted = false;
                return new Event(Action.CANCEL, initialTarget);
            }
        }
        return NONE;
    }
    public synchronized Event onTime(long time) {
        if (down && time < downTime) return onCancel();
        if (!down || dragged || alreadyRecording || holdStarted
                || time - downTime < holdThresholdMillis) return NONE;
        holdStarted = true;
        return new Event(Action.START, initialTarget);
    }
    public synchronized Event onUp(long time, float x, float y) {
        if (!down) return NONE;
        Event movement = onMove(time, x, y);
        if (movement.action == Action.CANCEL || !down || dragged) {
            reset();
            return movement;
        }
        Action action = holdStarted || alreadyRecording ? Action.STOP : Action.START;
        // A delayed/missing hold timer must not turn an intended release into a latched recording.
        if (!holdStarted && !alreadyRecording && time - downTime >= holdThresholdMillis) {
            action = Action.NONE;
        }
        Event event = action == Action.NONE ? NONE : new Event(action, initialTarget);
        reset();
        return event;
    }
    public synchronized Event onCancel() {
        Event event = down && holdStarted ? new Event(Action.CANCEL, initialTarget) : NONE;
        reset();
        return event;
    }

    private void reset() {
        down = false;
        holdStarted = false;
        alreadyRecording = false;
        dragged = false;
        initialTarget = null;
    }
}
