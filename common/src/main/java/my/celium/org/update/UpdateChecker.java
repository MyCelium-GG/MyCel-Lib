package my.celium.org.update;

import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import my.celium.org.internal.Links;
import my.celium.org.internal.MycelExecutors;
import my.celium.org.logging.MycelLog;
import my.celium.org.metadata.ModMetadata;

/**
 * Optional asynchronous update checker.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>never blocks the game thread or startup (everything runs on Mycel's
 *       shared background pool);</li>
 *   <li>strict timeouts (8s connect, 12s total) and a 256&nbsp;KiB response cap;</li>
 *   <li>HTTPS only - any other scheme is refused;</li>
 *   <li>results cached per mod (re-checked at most once per 6 hours, after a
 *       failure at most every 30 minutes);</li>
 *   <li>at most one chatty line per mod and new version; everything else is debug;</li>
 *   <li>any failure (DNS, TLS, HTTP error, malformed JSON) degrades to silence.</li>
 * </ul>
 *
 * <p>Expected document shape (extra fields ignored):
 * <pre>{@code {"version": "1.2.0", "url": "https://example.com/mymod"}}</pre>
 *
 * <p>A mod opts in by setting {@code updateUrl} in its {@link ModMetadata} and
 * opts out by leaving it {@code null}. The global {@code mycel.json} flag
 * {@code enableUpdateChecker} disables all checks. No update service is
 * hardcoded - any HTTPS endpoint serving the shape above works.
 */
public final class UpdateChecker {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(8);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(12);
    private static final int MAX_BYTES = 256 * 1024;
    private static final long CACHE_MILLIS = 6L * 60 * 60 * 1000;
    private static final long RETRY_MILLIS = 30L * 60 * 1000;
    private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}");

    /** Created by the first check, so a machine where no HTTP client can be made still starts the game. */
    private static final class Http {
        static final HttpClient CLIENT = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .executor(MycelExecutors.async())
                .build();
    }

    private static final Map<String, UpdateResult> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Long> FAILED = new ConcurrentHashMap<>();
    private static final Map<String, String> ANNOUNCED = new ConcurrentHashMap<>();
    private static final Set<String> RUNNING = ConcurrentHashMap.newKeySet();
    private static volatile boolean globallyEnabled = true;

    private UpdateChecker() {
    }

    /**
     * Called by {@code Mycel} from the global config; mods should not call this.
     *
     * @param enabled whether any checks may run
     * @hidden
     */
    public static void setGloballyEnabled(boolean enabled) {
        globallyEnabled = enabled;
    }

    /**
     * Queues an update check for {@code mod}. No-op when globally disabled,
     * when the mod has no {@code updateUrl}, or when a fresh cached result exists.
     *
     * @param mod the mod to check
     */
    public static void check(ModMetadata mod) {
        Objects.requireNonNull(mod, "mod");
        if (!globallyEnabled || mod.updateUrl() == null || !due(mod.id()) || !RUNNING.add(mod.id())) {
            return;
        }
        try {
            MycelExecutors.async().execute(() -> {
                try {
                    UpdateResult result = query(mod);
                    CACHE.put(mod.id(), result);
                    FAILED.remove(mod.id());
                    announceIfNeeded(result);
                } catch (Exception | LinkageError e) {
                    FAILED.put(mod.id(), System.currentTimeMillis());
                    MycelLog.debug("Update check for '{}' failed quietly: {}", mod.id(), e.toString());
                } finally {
                    RUNNING.remove(mod.id());
                }
            });
        } catch (RuntimeException e) {
            RUNNING.remove(mod.id());
            MycelLog.debug("Update check for '{}' could not start: {}", mod.id(), e.toString());
        }
    }

    private static boolean due(String modId) {
        long now = System.currentTimeMillis();
        UpdateResult cached = CACHE.get(modId);
        Long failed = FAILED.get(modId);
        return (cached == null || now - cached.checkedAtMillis() >= CACHE_MILLIS)
                && (failed == null || now - failed >= RETRY_MILLIS);
    }

    /**
     * Last result for a mod, or {@code null} when never checked.
     *
     * @param modId the mod id
     * @return the result, or {@code null}
     */
    public static UpdateResult lastResult(String modId) {
        return CACHE.get(modId);
    }

    private static void announceIfNeeded(UpdateResult result) {
        if (result.updateAvailable() && !result.latestVersion().equals(ANNOUNCED.put(result.modId(), result.latestVersion()))) {
            MycelLog.infoMod(result.modId(), "Update available: {} -> {}. See {}",
                    result.currentVersion(), result.latestVersion(),
                    result.url() == null ? "the project page" : result.url());
        }
    }

    private static UpdateResult query(ModMetadata mod) throws Exception {
        URI uri = URI.create(mod.updateUrl());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IllegalArgumentException("Refusing non-HTTPS update URL: " + mod.updateUrl());
        }
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("User-Agent", "Mycel/" + my.celium.org.Mycel.getVersion() + " (update-check)")
                .GET()
                .build();
        // The request's own timeout ends with the headers; the future's covers a body that never ends.
        CompletableFuture<HttpResponse<byte[]>> pending = Http.CLIENT.sendAsync(request,
                HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), MAX_BYTES));
        HttpResponse<byte[]> response;
        try {
            response = pending.get(REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } finally {
            pending.cancel(true);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        return parse(mod, new String(response.body(), StandardCharsets.UTF_8), System.currentTimeMillis());
    }

    /** Reads an update document. The text comes from the network: only plain versions and web links get through. */
    static UpdateResult parse(ModMetadata mod, String document, long now) {
        JsonObject json = JsonParser.parseString(document).getAsJsonObject();
        if (!json.has("version") || !json.get("version").isJsonPrimitive()) {
            throw new IllegalStateException("Update document has no 'version' string");
        }
        String latest = json.get("version").getAsString().trim();
        if (!VERSION.matcher(latest).matches()) {
            throw new IllegalStateException("Implausible version string");
        }
        String url = json.has("url") && json.get("url").isJsonPrimitive()
                ? json.get("url").getAsString().trim()
                : null;
        return new UpdateResult(mod.id(), mod.version(), latest, Links.web(url) == null ? null : url,
                compareVersions(latest, mod.version()) > 0, now);
    }

    /**
     * Compares versions: a leading {@code v} and {@code +build} metadata are
     * ignored, segments are separated by dots and dashes, numbers compare as
     * numbers (also inside names: {@code beta10} is newer than {@code beta9}),
     * and a missing segment counts as {@code 0}, so a release beats its own
     * pre-releases. Returns negative/zero/positive like {@link Comparable#compareTo}.
     */
    static int compareVersions(String a, String b) {
        String[] left = segments(a);
        String[] right = segments(b);
        int length = Math.max(left.length, right.length);
        for (int i = 0; i < length; i++) {
            String l = i < left.length ? left[i] : "0";
            String r = i < right.length ? right[i] : "0";
            int compared = compareSegment(l, r);
            if (compared != 0) {
                return compared;
            }
        }
        return 0;
    }

    private static String[] segments(String version) {
        String core = version.trim();
        int build = core.indexOf('+');
        if (build > 0) {
            core = core.substring(0, build);
        }
        if (core.length() > 1 && (core.charAt(0) == 'v' || core.charAt(0) == 'V') && digit(core.charAt(1))) {
            core = core.substring(1);
        }
        return core.split("[.\\-]");
    }

    private static int compareSegment(String l, String r) {
        boolean leftNumber = !l.isEmpty() && l.chars().allMatch(c -> digit((char) c));
        boolean rightNumber = !r.isEmpty() && r.chars().allMatch(c -> digit((char) c));
        if (leftNumber != rightNumber) {
            return leftNumber ? 1 : -1; // numeric beats qualifier ("1.2" > "1.2-beta")
        }
        int i = 0;
        int j = 0;
        while (i < l.length() && j < r.length()) {
            int compared;
            if (digit(l.charAt(i)) && digit(r.charAt(j))) {
                int endLeft = endOfNumber(l, i);
                int endRight = endOfNumber(r, j);
                compared = new BigInteger(l.substring(i, endLeft)).compareTo(new BigInteger(r.substring(j, endRight)));
                i = endLeft;
                j = endRight;
            } else {
                compared = Character.compare(Character.toLowerCase(l.charAt(i++)), Character.toLowerCase(r.charAt(j++)));
            }
            if (compared != 0) {
                return compared;
            }
        }
        return Integer.compare(l.length() - i, r.length() - j);
    }

    private static int endOfNumber(String text, int from) {
        int end = from;
        while (end < text.length() && digit(text.charAt(end))) {
            end++;
        }
        return end;
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }
}
