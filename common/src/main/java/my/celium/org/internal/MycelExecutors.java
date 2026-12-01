package my.celium.org.internal;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import my.celium.org.logging.MycelLog;

/**
 * Internal shared executor for safe background work (update checks and other
 * non-game-thread IO).
 *
 * <p>Not public API. Exactly one cached pool exists no matter how many mods
 * use Mycel; threads are daemons and die after 60s idle. Background work must
 * never touch world state - schedule the game-thread part with
 * {@code MycelScheduler} instead.
 *
 * <p>The pool lives as long as the game. A stopping server waits a moment for the mods' tasks
 * (they may be saving), but never interrupts them: an interrupt would cut a write short, and the
 * same pool serves the client and the next world.
 */
public final class MycelExecutors {
    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static final long DRAIN_MILLIS = 5_000;
    private static final Object ACTIVE_LOCK = new Object();
    private static int active;

    private static final class Pool {
        static final ExecutorService INSTANCE = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "mycel-async-" + COUNTER.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    private MycelExecutors() {
    }

    /** The pool itself, for work a stopping server need not wait for (HTTP). */
    public static ExecutorService async() {
        return Pool.INSTANCE;
    }

    /** Runs a mod's task; failures are logged, and a stopping server waits for it. */
    public static void run(Runnable task) {
        synchronized (ACTIVE_LOCK) {
            active++;
        }
        boolean queued = false;
        try {
            async().execute(() -> {
                try {
                    Guard.run("A background task", task);
                } finally {
                    finished();
                }
            });
            queued = true;
        } finally {
            if (!queued) {
                finished();
            }
        }
    }

    private static void finished() {
        synchronized (ACTIVE_LOCK) {
            active--;
            ACTIVE_LOCK.notifyAll();
        }
    }

    /** Called on server stop: gives running tasks a few seconds to finish. */
    public static void drain() {
        drain(DRAIN_MILLIS);
    }

    static boolean drain(long millis) {
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        synchronized (ACTIVE_LOCK) {
            while (active > 0) {
                long left = TimeUnit.NANOSECONDS.toMillis(until - System.nanoTime());
                if (left <= 0) {
                    MycelLog.warn("{} background task(s) still running while the server stops", active);
                    return false;
                }
                try {
                    ACTIVE_LOCK.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }
}
