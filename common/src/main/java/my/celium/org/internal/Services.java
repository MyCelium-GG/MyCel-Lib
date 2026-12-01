package my.celium.org.internal;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

import my.celium.org.logging.MycelLog;

/**
 * Internal {@link ServiceLoader} lookup. The universal jar lists every loader's implementation, so
 * one that cannot load here is skipped. When the thread's class loader finds nothing (a mod's own
 * worker thread), Mycel's class loader is asked.
 */
public final class Services {
    private static final int MAX_FAILURES = 16;

    private Services() {
    }

    public static <T> List<T> load(Class<T> type) {
        List<T> found = collect(ServiceLoader.load(type));
        return found.isEmpty() ? collect(ServiceLoader.load(type, Services.class.getClassLoader())) : found;
    }

    private static <T> List<T> collect(ServiceLoader<T> loader) {
        List<T> found = new ArrayList<>();
        Iterator<T> providers = loader.iterator();
        int failures = 0;
        while (failures < MAX_FAILURES) {
            try {
                if (!providers.hasNext()) {
                    break;
                }
                found.add(providers.next());
            } catch (ServiceConfigurationError | LinkageError e) {
                failures++;
                MycelLog.debug("Skipping a service that does not load here: {}", e.toString());
            }
        }
        return found;
    }
}
