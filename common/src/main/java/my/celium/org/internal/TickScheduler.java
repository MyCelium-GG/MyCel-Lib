package my.celium.org.internal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.PriorityQueue;

import my.celium.org.schedule.ScheduledTask;

/**
 * Internal server-thread task queue, pumped once per server tick by the
 * loader modules.
 *
 * <p>Not public API; use {@code MycelScheduler}.
 */
public final class TickScheduler {
    /** {@code order} keeps tasks due in the same tick in the order they were added. */
    private record Once(long tick, long order, Runnable task) {
    }

    private static final class Repeating implements ScheduledTask {
        final long interval;
        final Runnable task;
        long nextTick;
        volatile boolean cancelled;

        Repeating(long startTick, long interval, Runnable task) {
            this.nextTick = startTick;
            this.interval = interval;
            this.task = task;
        }

        @Override
        public void cancel() {
            cancelled = true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        /** An earlier task of the same tick may have cancelled this one. */
        void runUnlessCancelled() {
            if (!cancelled) {
                task.run();
            }
        }
    }

    private static final PriorityQueue<Once> ONCE =
            new PriorityQueue<>(Comparator.comparingLong(Once::tick).thenComparingLong(Once::order));
    private static final List<Repeating> REPEATING = new ArrayList<>();
    private static long tick;
    private static long order;

    private TickScheduler() {
    }

    public static synchronized void runLater(long delayTicks, Runnable task) {
        ONCE.add(new Once(after(Math.max(0, delayTicks)), order++, task));
    }

    public static synchronized ScheduledTask runEvery(long intervalTicks, Runnable task) {
        if (intervalTicks < 1) {
            throw new IllegalArgumentException("intervalTicks must be >= 1");
        }
        Repeating repeating = new Repeating(after(intervalTicks), intervalTicks, task);
        REPEATING.add(repeating);
        return repeating;
    }

    /** The tick {@code delay} ticks from now; huge delays mean "never" instead of wrapping around to "now". */
    private static long after(long delay) {
        return delay > Long.MAX_VALUE - tick ? Long.MAX_VALUE : tick + delay;
    }

    /** Advances one tick, running everything due. Runs on the server thread. */
    public static void tick() {
        List<Runnable> due = new ArrayList<>();
        synchronized (TickScheduler.class) {
            tick++;
            while (!ONCE.isEmpty() && ONCE.peek().tick() <= tick) {
                due.add(ONCE.poll().task());
            }
            Iterator<Repeating> repeating = REPEATING.iterator();
            while (repeating.hasNext()) {
                Repeating entry = repeating.next();
                if (entry.cancelled) {
                    repeating.remove();
                } else if (entry.nextTick <= tick) {
                    due.add(entry::runUnlessCancelled);
                    entry.nextTick = after(entry.interval);
                }
            }
        }
        for (Runnable task : due) {
            Guard.run("A scheduled server task", task);
        }
    }

    /** Drops all queued server tasks (called on server stop). */
    public static synchronized void clear() {
        ONCE.clear();
        for (Repeating repeating : REPEATING) {
            repeating.cancel();
        }
        REPEATING.clear();
    }

    static synchronized long currentTick() {
        return tick;
    }
}
