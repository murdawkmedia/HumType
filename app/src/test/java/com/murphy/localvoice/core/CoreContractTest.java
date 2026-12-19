package com.murphy.localvoice.core;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** Standalone contract tests: run with java -ea; no Android or downloaded test framework. */
public final class CoreContractTest {
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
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
        run("text fingerprint hashes exact UTF16BE code units", () -> {
            equal("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                    DestinationGuard.fingerprint(""));
            equal("e265e98c934ff1ff7d55359eed484c4581b3c372bac922350c645fb5fd937280",
                    DestinationGuard.fingerprint("abc"));
            equal("8eb8c4d342e7d213185e92119ad84ee74869990da9b37088ebb797ebd0fd45d5",
                    DestinationGuard.fingerprint("\u00e9\ud83d\ude80"));
            equal(DestinationGuard.fingerprint("\u00e9\ud83d\ude80"),
                    DestinationGuard.fingerprint(new StringBuilder("\u00e9\ud83d\ude80")));
            check(!DestinationGuard.fingerprint("a").equals(DestinationGuard.fingerprint("b")),
                    "different text fingerprint");
            same(null, DestinationGuard.fingerprint(null));
        });
        run("lone high surrogate differs from literal question mark", () -> {
            check(!DestinationGuard.fingerprint("\ud800").equals(DestinationGuard.fingerprint("?")),
                    "high surrogate must not be replaced during hashing");
        });
        run("lone low surrogate differs from literal question mark", () -> {
            check(!DestinationGuard.fingerprint("\udc00").equals(DestinationGuard.fingerprint("?")),
                    "low surrogate must not be replaced during hashing");
        });
        run("lone high and low surrogates have distinct fingerprints", () -> {
            check(!DestinationGuard.fingerprint("\ud800").equals(DestinationGuard.fingerprint("\udc00")),
                    "distinct malformed code units must remain distinct");
        });
        run("malformed editor change permanently invalidates target", () -> {
            DestinationGuard guard = new DestinationGuard();
            DestinationGuard.Snapshot initial = make("example.editor", 1, "editor", 1,
                    DestinationGuard.fingerprint("?"), 0, 0, false, false, true);
            long generation = guard.bind(initial);
            check(!guard.observe(make("example.editor", 1, "editor", 1,
                    DestinationGuard.fingerprint("\ud800"), 0, 0, false, false, true)),
                    "malformed editor change rejected");
            same(null, guard.claimCommit(generation, initial));
        });
        run("snapshot never retains arbitrary text as fingerprint", () -> {
            DestinationGuard.Snapshot unknown = make("example.editor", 1, "editor", 1,
                    "generated fixture text", 0, 0, false, false, true);
            same(null, unknown.textFingerprint);
            check(!DestinationGuard.eligible(unknown), "raw text is not a digest");
        });
        run("eligibility requires fully observable safe editor", () -> {
            check(DestinationGuard.eligible(snapshot()), "eligible generated editor");
            check(!DestinationGuard.eligible(null), "missing editor");
            check(!DestinationGuard.eligible(make("", 1, "editor", 1, HASH_A, 0, 0,
                    false, false, true)), "unknown package");
            check(!DestinationGuard.eligible(make("example.editor", -1, "editor", 1, HASH_A,
                    0, 0, false, false, true)), "unknown window");
            check(!DestinationGuard.eligible(make("example.editor", 1, null, 1, HASH_A, 0, 0,
                    false, false, true)), "unknown editor identity");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 0, HASH_A,
                    0, 0, false, false, true)), "unknown session");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 1, null,
                    0, 0, false, false, true)), "unknown text");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 1, HASH_A,
                    -1, 0, false, false, true)), "unknown selection start");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 1, HASH_A,
                    0, -1, false, false, true)), "unknown selection end");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 1, HASH_A,
                    0, 0, true, false, true)), "protected field");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 1, HASH_A,
                    0, 0, false, true, true)), "active composition");
            check(!DestinationGuard.eligible(make("example.editor", 1, "editor", 1, HASH_A,
                    0, 0, false, false, false)), "unobservable editor");
        });
        run("matching observable editor permits exactly one commit", () -> {
            DestinationGuard guard = new DestinationGuard();
            DestinationGuard.Snapshot initial = snapshot();
            long generation = guard.bind(initial);
            check(guard.observe(snapshot()), "same target");
            DestinationGuard.CommitToken token = guard.claimCommit(generation, snapshot());
            check(token != null, "one claim");
            same(initial, token.target);
            check(token.generation == generation, "claim generation");
            same(null, guard.claimCommit(generation, snapshot()));
        });
        for (String field : new String[] {"package", "window", "view", "session", "text",
                "start", "end", "protected", "composing", "observable"}) {
            run("change of " + field + " permanently invalidates initial binding", () -> {
                DestinationGuard guard = new DestinationGuard();
                long generation = guard.bind(snapshot());
                check(!guard.observe(changed(field, 2)), "changed target rejected");
                check(!guard.observe(snapshot()), "return does not rearm");
                same(null, guard.claimCommit(generation, snapshot()));
                check(guard.acceptsResult(generation), "result stays recoverable");
            });
        }
        run("unobserved current mismatch blocks commit permanently", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            same(null, guard.claimCommit(generation, changed("text", 2)));
            same(null, guard.claimCommit(generation, snapshot()));
        });
        run("unknown focus permanently invalidates binding", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            check(!guard.observe(null), "lost focus");
            same(null, guard.claimCommit(generation, snapshot()));
        });
        run("draft edits block automatic insertion but retain result", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            guard.draftChanged();
            check(!guard.observe(snapshot()), "draft change latched");
            same(null, guard.claimCommit(generation, snapshot()));
            check(guard.acceptsResult(generation), "retain original ASR result");
        });
        run("cancellation rejects late recognition and insertion", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            guard.cancel();
            check(!guard.acceptsResult(generation), "cancelled result rejected");
            same(null, guard.claimCommit(generation, snapshot()));
        });
        run("new explicit binding is required after target changes", () -> {
            DestinationGuard guard = new DestinationGuard();
            long prior = guard.bind(snapshot());
            DestinationGuard.Snapshot replacement = changed("session", 2);
            guard.observe(replacement);
            same(null, guard.claimCommit(prior, replacement));
            long next = guard.bind(replacement);
            check(next != prior, "fresh generation");
            check(!guard.acceptsResult(prior), "stale result rejected");
            check(guard.acceptsResult(next), "current result accepted");
            check(guard.claimCommit(next, replacement) != null, "explicit binding permits insertion");
        });
        run("stale callbacks cannot invalidate newer binding", () -> {
            DestinationGuard guard = new DestinationGuard();
            long stale = guard.bind(snapshot());
            long fresh = guard.bind(snapshot());
            same(null, guard.claimCommit(stale, changed("text", 2)));
            check(guard.claimCommit(fresh, snapshot()) != null, "new binding unaffected");
        });
        run("unknown initial target never acquires later editor automatically", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(null);
            check(!guard.observe(snapshot()), "no target acquisition");
            same(null, guard.target());
            same(null, guard.claimCommit(generation, snapshot()));
            check(guard.acceptsResult(generation), "unknown target result retained");
        });
        run("unbound guard refuses results and insertion", () -> {
            DestinationGuard guard = new DestinationGuard();
            check(!guard.acceptsResult(0), "no active result");
            check(!guard.observe(snapshot()), "no active target");
            same(null, guard.claimCommit(0, snapshot()));
        });
        run("uncertain void commit is never retried", () -> {
            DestinationGuard guard = new DestinationGuard();
            long generation = guard.bind(snapshot());
            AtomicInteger calls = new AtomicInteger();
            DestinationGuard.CommitToken token = guard.claimCommit(generation, snapshot());
            check(token != null, "first claim");
            calls.incrementAndGet(); // Platform could have committed before throwing or disconnecting.
            if (guard.claimCommit(generation, snapshot()) != null) calls.incrementAndGet();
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
                    if (guard.claimCommit(generation, snapshot()) != null) claims.incrementAndGet();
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
        return make("example.editor", 1, "editor", 1, HASH_A, 0, 0, false, false, true);
    }

    private static DestinationGuard.Snapshot changed(String field, int value) {
        return make(field.equals("package") ? "example.other" : "example.editor",
                field.equals("window") ? value : 1,
                field.equals("view") ? "other-editor" : "editor",
                field.equals("session") ? value : 1,
                field.equals("text") ? HASH_B : HASH_A,
                field.equals("start") ? value : 0,
                field.equals("end") ? value : 0,
                field.equals("protected"), field.equals("composing"), !field.equals("observable"));
    }

    private static DestinationGuard.Snapshot make(String pkg, int window, String view,
            long session, String fingerprint, int start, int end,
            boolean protectedField, boolean composing, boolean observable) {
        return new DestinationGuard.Snapshot(pkg, window, view, session, fingerprint,
                start, end, protectedField, composing, observable);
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
