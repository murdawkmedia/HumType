package com.murdawkmedia.humtype.core;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** Standalone contract tests: run with java -ea; no Android or downloaded test framework. */
public final class CoreContractTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        run("listening goes on until the last word is finished", () -> {
            StopTail quiet = new StopTail(0);
            quiet.heard(9000, 1000);
            check(!quiet.done(1000, 1400), "always wait half a second");
            check(quiet.done(1000, 1500), "then close when it is quiet");
            StopTail talking = new StopTail(0);
            for (int now = 100; now <= 1900; now += 100) talking.heard(9000, now);
            check(!talking.done(1000, 1900), "keep listening while speech goes on");
            for (int now = 2000; now <= 2100; now += 100) talking.heard(100, now);
            check(!talking.done(1000, 2100), "a short gap is not the end");
            talking.heard(100, 2200);
            check(talking.done(1000, 2200), "close after a pause");
            for (int now = 2300; now <= 9000; now += 100) talking.heard(9000, now);
            check(talking.done(7500, 9000), "never more than a second and a half");
            StopTail hiss = new StopTail(0);
            for (int now = 100; now <= 1500; now += 100) hiss.heard(8, now);
            check(hiss.done(1000, 1500), "faint hiss is not speech");
            StopTail soft = new StopTail(0);
            soft.heard(9000, 500);
            soft.heard(900, 1400);
            check(!soft.done(1000, 1600), "a soft ending counts as speech");
        });
        run("stops after quiet, but never before the first words", () -> {
            StopTail tail = new StopTail(0);
            for (int now = 100; now <= 20000; now += 100) tail.heard(120, now);
            check(!tail.wentQuiet(3000, 20000), "a quiet room is not the end");
            tail.heard(9000, 20100);
            tail.heard(9000, 20200);
            check(!tail.wentQuiet(3000, 40000), "a bump or the buzz is not speech");
            for (int now = 40100; now <= 41000; now += 100) tail.heard(6000, now);
            for (int now = 41100; now <= 43900; now += 100) tail.heard(120, now);
            check(!tail.wentQuiet(3000, 43900), "a pause to think is allowed");
            check(tail.wentQuiet(3000, 44000), "then stop");
        });
        run("shaky taps start once and stop once", () -> {
            GestureMachine m = GestureMachine.steady(10);
            m.onDown(0, 0, 0, false, snapshot());
            action(m.onTime(900), GestureMachine.Action.NONE);
            m.onMove(1000, 6, 6);
            action(m.onUp(2000, 6, 6), GestureMachine.Action.START);
            m.onDown(2999, 0, 0, true, snapshot());
            action(m.onUp(3100, 0, 0), GestureMachine.Action.NONE);
            m.onDown(3200, 0, 0, true, snapshot());
            action(m.onUp(5000, 0, 0), GestureMachine.Action.STOP);
            m.onDown(5999, 0, 0, false, snapshot());
            action(m.onUp(6010, 0, 0), GestureMachine.Action.NONE);
            m.onDown(6100, 0, 0, false, snapshot());
            m.onMove(6200, 40, 0);
            action(m.onUp(6300, 40, 0), GestureMachine.Action.NONE);
        });
        run("bounce uses second down even across 500 ms", () -> {
            GestureMachine m = gesture();
            m.onDown(0, 0, 0, false, snapshot());
            action(m.onUp(100, 0, 0), GestureMachine.Action.START);
            m.onDown(599, 0, 0, true, snapshot());
            action(m.onUp(620, 0, 0), GestureMachine.Action.CANCEL);
            m.onDown(1119, 0, 0, false, snapshot());
            action(m.onTime(1700), GestureMachine.Action.NONE);
            action(m.onUp(1800, 0, 0), GestureMachine.Action.NONE);
        });
        run("toggle stop and restart at exact boundary", () -> {
            GestureMachine m = gesture();
            m.onDown(0, 0, 0, false, snapshot());
            m.onUp(100, 0, 0);
            m.onDown(600, 0, 0, true, snapshot());
            action(m.onUp(700, 0, 0), GestureMachine.Action.STOP);
            m.onDown(1199, 0, 0, false, snapshot());
            action(m.onUp(1199, 0, 0), GestureMachine.Action.NONE);
            m.onDown(1200, 0, 0, false, snapshot());
            action(m.onUp(1250, 0, 0), GestureMachine.Action.START);
        });
        run("owned hold cancellation debounces repeats", () -> {
            GestureMachine m = gesture();
            m.onDown(0, 0, 0, false, snapshot());
            m.onTime(500);
            action(m.onCancel(900), GestureMachine.Action.CANCEL);
            m.onDown(1399, 0, 0, false, snapshot());
            action(m.onUp(1410, 0, 0), GestureMachine.Action.NONE);
        });
        run("external cancel retires hold timer and debounces", () -> {
            GestureMachine m = gesture();
            m.onDown(0, 0, 0, false, snapshot());
            m.onFinished(10);
            action(m.onTime(501), GestureMachine.Action.NONE);
            m.onDown(509, 0, 0, false, snapshot());
            action(m.onUp(520, 0, 0), GestureMachine.Action.NONE);
        });
        run("snap uses actual bubble center and margins", () -> {
            equal(4, BubbleLayoutMath.snapX(119, 320, 80, 4));
            equal(236, BubbleLayoutMath.snapX(120, 320, 80, 4));
            equal(156, BubbleLayoutMath.snapX(400, 320, 160, 4));
            equal(0, BubbleLayoutMath.snapX(-50, 60, 80, 4));
            equal(2, BubbleLayoutMath.snapX(20, 84, 80, 4));
        });
        run("short tap starts at initial target", () -> {
            GestureMachine machine = gesture();
            DestinationGuard.Snapshot target = snapshot();
            action(machine.onDown(100, 10, 10, false, target), GestureMachine.Action.NONE);
            GestureMachine.Event event = machine.onUp(200, 10, 10);
            action(event, GestureMachine.Action.START);
            same(target, event.target);
            action(machine.onUp(210, 10, 10), GestureMachine.Action.NONE);
        });
        run("tap stops existing recording", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, true, snapshot());
            action(machine.onUp(150, 0, 0), GestureMachine.Action.STOP);
        });
        run("hold starts at threshold and releases once", () -> {
            GestureMachine machine = gesture();
            DestinationGuard.Snapshot target = snapshot();
            machine.onDown(100, 0, 0, false, target);
            action(machine.onTime(599), GestureMachine.Action.NONE);
            GestureMachine.Event start = machine.onTime(600);
            action(start, GestureMachine.Action.START);
            same(target, start.target);
            action(machine.onTime(900), GestureMachine.Action.NONE);
            action(machine.onUp(1000, 0, 0), GestureMachine.Action.STOP);
            action(machine.onCancel(700), GestureMachine.Action.NONE);
        });
        run("long release with delayed timer does not leave recording running", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            action(machine.onUp(700, 0, 0), GestureMachine.Action.NONE);
            action(machine.onTime(701), GestureMachine.Action.NONE);
        });
        run("hold on existing recording stops on release", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, true, snapshot());
            action(machine.onTime(600), GestureMachine.Action.NONE);
            action(machine.onUp(900, 0, 0), GestureMachine.Action.STOP);
        });
        run("drag prevents dictation for rest of gesture", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            action(machine.onMove(200, 20, 0), GestureMachine.Action.NONE);
            action(machine.onMove(300, 0, 0), GestureMachine.Action.NONE);
            action(machine.onTime(700), GestureMachine.Action.NONE);
            action(machine.onUp(800, 0, 0), GestureMachine.Action.NONE);
        });
        run("jitter inside slop permits tap", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            action(machine.onMove(130, 3, 4), GestureMachine.Action.NONE);
            action(machine.onUp(150, 3, 4), GestureMachine.Action.START);
        });
        run("drag cancels recording started by this hold once", () -> {
            GestureMachine machine = gesture();
            DestinationGuard.Snapshot target = snapshot();
            machine.onDown(100, 0, 0, false, target);
            machine.onTime(600);
            GestureMachine.Event event = machine.onMove(700, 20, 0);
            action(event, GestureMachine.Action.CANCEL);
            same(target, event.target);
            action(machine.onMove(710, 30, 0), GestureMachine.Action.NONE);
            action(machine.onUp(800, 30, 0), GestureMachine.Action.NONE);
        });
        run("drag preserves recording that predates gesture", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, true, snapshot());
            action(machine.onMove(200, 20, 0), GestureMachine.Action.NONE);
            action(machine.onUp(800, 20, 0), GestureMachine.Action.NONE);
        });
        run("cancel before recording causes no controller action", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            action(machine.onCancel(700), GestureMachine.Action.NONE);
            action(machine.onTime(800), GestureMachine.Action.NONE);
            action(machine.onUp(900, 0, 0), GestureMachine.Action.NONE);
        });
        run("cancel of owned hold cancels recording once", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            machine.onTime(600);
            action(machine.onCancel(700), GestureMachine.Action.CANCEL);
            action(machine.onCancel(700), GestureMachine.Action.NONE);
        });
        run("second pointer cannot replace initial binding", () -> {
            GestureMachine machine = gesture();
            DestinationGuard.Snapshot initial = snapshot();
            machine.onDown(100, 0, 0, false, initial);
            machine.onDown(150, 0, 0, false, changed("package", 2));
            same(initial, machine.onUp(200, 0, 0).target);
        });
        run("release detects drag even without move event", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            action(machine.onUp(200, 100, 100), GestureMachine.Action.NONE);
            machine.onDown(300, 0, 0, false, snapshot());
            machine.onTime(800);
            action(machine.onUp(900, 100, 100), GestureMachine.Action.CANCEL);
        });
        run("nonfinite pointer coordinates fail closed", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            machine.onMove(200, Float.NaN, 0);
            action(machine.onUp(300, 0, 0), GestureMachine.Action.NONE);
            action(machine.onDown(400, Float.POSITIVE_INFINITY, 0, false, snapshot()),
                    GestureMachine.Action.NONE);
            action(machine.onUp(450, 0, 0), GestureMachine.Action.NONE);
        });
        run("backwards release cancels owned recording", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            machine.onTime(600);
            action(machine.onUp(50, 0, 0), GestureMachine.Action.CANCEL);
        });
        run("old timer cannot start next gesture early", () -> {
            GestureMachine machine = gesture();
            machine.onDown(100, 0, 0, false, snapshot());
            machine.onCancel(200);
            machine.onDown(550, 0, 0, false, snapshot());
            action(machine.onTime(600), GestureMachine.Action.NONE);
            action(machine.onUp(650, 0, 0), GestureMachine.Action.START);
        });
        run("invalid gesture configuration rejected", () -> {
            illegalArgument(() -> new GestureMachine(0, 10));
            illegalArgument(() -> new GestureMachine(-1, 10));
            illegalArgument(() -> new GestureMachine(500, -1));
            illegalArgument(() -> new GestureMachine(500, Float.NaN));
            illegalArgument(() -> new GestureMachine(500, Float.POSITIVE_INFINITY));
        });
        run("snapshot fields are immutable", () -> {
            check(Modifier.isFinal(DestinationGuard.Snapshot.class.getModifiers()), "final snapshot");
            for (Field field : DestinationGuard.Snapshot.class.getFields()) {
                check(Modifier.isFinal(field.getModifiers()), "final snapshot field");
            }
        });
        run("snapshot holds no editor text", () -> {
            for (Field field : DestinationGuard.Snapshot.class.getFields())
                check(!field.getName().toLowerCase().contains("text"), "no text field");
        });
        run("eligibility needs a known, unprotected field", () -> {
            check(DestinationGuard.eligible(snapshot()), "eligible generated editor");
            check(!DestinationGuard.eligible(null), "missing editor");
            check(!DestinationGuard.eligible(make("", 1, "editor", 1, false)), "unknown package");
            check(!DestinationGuard.eligible(make("example.editor", -1, "editor", 1, false)), "unknown window");
            check(!DestinationGuard.eligible(make("example.editor", 1, null, 1, false)), "unknown editor");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 0, false)), "unknown session");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 1, true)), "protected field");
        });
        run("same field permits exactly one commit", () -> {
            DestinationGuard guard = new DestinationGuard();
            DestinationGuard.Snapshot initial = snapshot();
            long generation = guard.bind(initial);
            same(initial, guard.target());
            check(guard.claimCommit(generation, snapshot()), "one claim");
            check(!guard.claimCommit(generation, snapshot()), "no second claim");
        });
        for (String field : new String[] {"package", "window", "protected", "field"}) {
            run("another " + field + " blocks insertion but keeps the result", () -> {
                DestinationGuard guard = new DestinationGuard();
                long generation = guard.bind(snapshot());
                check(!guard.claimCommit(generation, changed(field, 2)), "changed target rejected");
                check(guard.acceptsResult(generation), "result stays recoverable");
                check(guard.claimCommit(generation, snapshot()), "original field still works");
            });
        }
        for (String field : new String[] {"view", "session"}) {
            run("app rebuilding only the " + field + " still inserts", () -> {
                DestinationGuard guard = new DestinationGuard();
                long generation = guard.bind(snapshot());
                check(guard.claimCommit(generation, changed(field, 2)), "same field");
            });
        }
        run("missing field blocks insertion but keeps the result", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            check(!guard.claimCommit(generation, null), "no field");
            check(guard.acceptsResult(generation), "result stays recoverable");
        });
        run("partial speech needs an explicit Insert", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            guard.requireExplicitInsert();
            check(!guard.claimCommit(generation, snapshot()), "not automatic");
            check(guard.acceptsResult(generation), "retain original ASR result");
            check(guard.claimCommit(guard.bind(snapshot()), snapshot()), "explicit insert works");
        });
        run("cancellation rejects late recognition and insertion", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            guard.cancel();
            check(!guard.acceptsResult(generation), "cancelled result rejected");
            check(!guard.claimCommit(generation, snapshot()), "no late insertion");
        });
        run("new explicit binding is required after target changes", () -> {
            DestinationGuard guard = new DestinationGuard();
            long prior = guard.bind(snapshot());
            DestinationGuard.Snapshot replacement = changed("field", 2);
            check(!guard.claimCommit(prior, replacement), "other field");
            long next = guard.bind(replacement);
            check(next != prior, "fresh generation");
            check(!guard.acceptsResult(prior), "stale result rejected");
            check(guard.acceptsResult(next), "current result accepted");
            check(guard.claimCommit(next, replacement), "explicit binding permits insertion");
        });
        run("stale callbacks cannot invalidate newer binding", () -> {
            DestinationGuard guard = new DestinationGuard();
            long stale = guard.bind(snapshot());
            long fresh = guard.bind(snapshot());
            check(!guard.claimCommit(stale, snapshot()), "stale claim");
            check(guard.claimCommit(fresh, snapshot()), "new binding unaffected");
        });
        run("unknown initial target never acquires later editor automatically", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(null);
            same(null, guard.target());
            check(!guard.claimCommit(generation, snapshot()), "no target acquisition");
            check(guard.acceptsResult(generation), "unknown target result retained");
        });
        run("unbound guard refuses results and insertion", () -> {
            DestinationGuard guard = new DestinationGuard();
            check(!guard.acceptsResult(0), "no active result");
            check(!guard.claimCommit(0, snapshot()), "no active target");
        });
        run("uncertain void commit is never retried", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            AtomicInteger calls = new AtomicInteger();
            check(guard.claimCommit(generation, snapshot()), "first claim");
            calls.incrementAndGet(); // Platform could have committed before throwing or disconnecting.
            if (guard.claimCommit(generation, snapshot())) calls.incrementAndGet();
            check(calls.get() == 1, "no retry after uncertain outcome");
        });
        run("concurrent callbacks receive only one commit claim", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger claims = new AtomicInteger();
            Runnable claim = () -> {
                try {
                    start.await();
                    if (guard.claimCommit(generation, snapshot())) claims.incrementAndGet();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
            };
            Thread first = new Thread(claim);
            Thread second = new Thread(claim);
            first.start();
            second.start();
            start.countDown();
            try {
                first.join();
                second.join();
            } catch (InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
            check(claims.get() == 1, "single concurrent claim");
        });
        System.out.println("Core contracts: " + passed + " passed, " + failed + " failed");
        if (failed > 0) throw new AssertionError("Core contract failures: " + failed);
    }

    private static GestureMachine gesture() {
        return new GestureMachine(500, 10);
    }

    private static DestinationGuard.Snapshot snapshot() {
        return make("example.editor", 1, "editor", 1, false);
    }

    /** "field" is a move to another field: both the view and the keyboard connection change. */
    private static DestinationGuard.Snapshot changed(String what, int value) {
        boolean field = what.equals("field");
        return make(what.equals("package") ? "example.other" : "example.editor",
                what.equals("window") ? value : 1,
                field || what.equals("view") ? "other-editor" : "editor",
                field || what.equals("session") ? value : 1, what.equals("protected"));
    }

    private static DestinationGuard.Snapshot make(String pkg, int window, String view,
            long session, boolean protectedField) {
        return new DestinationGuard.Snapshot(pkg, window, view, session, protectedField, false);
    }

    private static void run(String name, Runnable test) {
        try {
            test.run();
            passed++;
        } catch (Throwable failure) {
            failed++;
            System.err.println("FAIL " + name + ": " + failure.getClass().getSimpleName()
                    + " " + failure.getMessage());
        }
    }

    private static void action(GestureMachine.Event event, GestureMachine.Action expected) {
        check(event != null && event.action == expected, "expected action " + expected
                + ", got " + (event == null ? "null" : event.action));
    }

    private static void same(Object expected, Object actual) {
        check(expected == actual, "expected same reference");
    }

    private static void equal(Object expected, Object actual) {
        check(expected == null ? actual == null : expected.equals(actual), "value differs");
    }

    private static void illegalArgument(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("expected IllegalArgumentException");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
