package my.celium.org.internal.stats;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Counts per name between two sends. At most {@value #MAX_KEYS} names, so a caller that counts
 * something unbounded cannot fill the memory. Counts added while a send is under way are kept for
 * the next one.
 *
 * @hidden
 */
public final class Counters {
    private static final int MAX_KEYS = 200;
    private static final int MAX_LENGTH = 64;

    private final Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
    private Map<String, Integer> reported = Map.of();

    /** Counts one {@code key}. */
    public void add(String key) {
        if (key == null || key.isEmpty() || key.length() > MAX_LENGTH
                || (counts.size() >= MAX_KEYS && !counts.containsKey(key))) {
            return;
        }
        counts.computeIfAbsent(key, ignored -> new AtomicInteger()).incrementAndGet();
    }

    /** The counts to send, or {@code null} when nothing was counted. */
    public synchronized Map<String, Integer> snapshot() {
        Map<String, Integer> out = new TreeMap<>();
        counts.forEach((key, value) -> {
            int count = value.get();
            if (count > 0) {
                out.put(key, count);
            }
        });
        reported = out;
        return out.isEmpty() ? null : out;
    }

    /** The last {@link #snapshot} was sent: forget exactly what was in it. */
    public synchronized void sent() {
        reported.forEach((key, count) -> counts.computeIfPresent(key,
                (ignored, value) -> value.addAndGet(-count) > 0 ? value : null));
        reported = Map.of();
    }

    /** Drops everything, sent or not. */
    public synchronized void clear() {
        counts.clear();
        reported = Map.of();
    }
}
