package my.celium.org.internal;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

import my.celium.org.logging.MycelLog;

/**
 * Internal: runs code Mycel does not control (listeners, scheduled tasks, packet handlers) so that
 * a failure in one mod cannot take down the server or the other mods.
 *
 * <p>Errors such as {@code NoSuchMethodError} (a mod built for another Minecraft version) are
 * contained as well; only a failing JVM (out of memory, internal errors) is passed on. The first
 * failure is logged with its stack trace, repeats of the same one at most once a minute, so a task
 * that fails every tick cannot flood the log.
 */
public final class Guard {
    private static final long WINDOW_MILLIS = 60_000;
    private static final int MAX_TRACKED = 256;
    private static final Map<String, Repeats> SEEN = new ConcurrentHashMap<>();

    static LongSupplier clock = System::currentTimeMillis;

    private static final class Repeats {
        private long loggedAt;
        private int suppressed;
    }

    private Guard() {
    }

    /** Runs {@code task}; returns whether it finished without throwing. */
    public static boolean run(String what, Runnable task) {
        try {
            task.run();
            return true;
        } catch (Throwable error) {
            handle(what, error);
            return false;
        }
    }

    /** Logs a contained failure; passes on errors nobody should continue from. */
    public static void handle(String what, Throwable error) {
        if (error instanceof VirtualMachineError fatal && !(error instanceof StackOverflowError)) {
            throw fatal;
        }
        int suppressed = admit(what, error);
        if (suppressed == 0) {
            MycelLog.warn("{} failed; continuing without it", what, error);
        } else if (suppressed > 0) {
            MycelLog.warn("{} keeps failing ({} more times since the last line): {}", what, suppressed,
                    error.toString());
        }
    }

    /** 0: log it in full; above 0: log one line for that many repeats; -1: stay quiet. */
    static int admit(String what, Throwable error) {
        StackTraceElement[] frames = error.getStackTrace();
        String key = what + '|' + error.getClass().getName() + '|' + (frames.length == 0 ? "" : frames[0]);
        if (SEEN.size() >= MAX_TRACKED && !SEEN.containsKey(key)) {
            SEEN.clear();
        }
        long now = clock.getAsLong();
        boolean[] first = new boolean[1];
        Repeats repeats = SEEN.computeIfAbsent(key, ignored -> {
            first[0] = true;
            Repeats created = new Repeats();
            created.loggedAt = now;
            return created;
        });
        if (first[0]) {
            return 0;
        }
        synchronized (repeats) {
            repeats.suppressed++;
            if (now - repeats.loggedAt < WINDOW_MILLIS) {
                return -1;
            }
            int count = repeats.suppressed;
            repeats.suppressed = 0;
            repeats.loggedAt = now;
            return count;
        }
    }

    static void resetForTesting() {
        SEEN.clear();
        clock = System::currentTimeMillis;
    }
}
