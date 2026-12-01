package my.celium.org.internal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import my.celium.org.logging.MycelLog;

/**
 * Internal Gson-backed storage for {@code config/<modid>.json} files.
 *
 * <p>Not public API. Broken files are kept as {@code .bak} (never deleted), and
 * writes are atomic, see {@link AtomicFiles}.
 */
public final class JsonConfigStore {
    public static final String VERSION_KEY = "mycel_config_version";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int MAX_BYTES = 1024 * 1024;

    /**
     * What reading a config file gave.
     *
     * @param root    the content; empty unless {@code problem} is {@code null}
     * @param text    the file's exact text, or {@code null} when there is none to compare with
     * @param problem why the content cannot be used, or {@code null} when it can (a missing file can)
     * @param usable  whether the file could be read at all; {@code false} means leave it alone
     */
    public record Loaded(JsonObject root, String text, String problem, boolean usable) {
        public boolean ok() {
            return problem == null;
        }
    }

    private JsonConfigStore() {
    }

    /** Resolves (and creates the parent of) {@code config/<modId>.json}. */
    public static Path fileFor(String modId) {
        Path dir = PlatformHolder.get().configDir();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            MycelLog.warnMod(modId, "Could not create config dir {}: {}", dir, e.toString());
        }
        return dir.resolve(modId + ".json");
    }

    /** Reads the file without changing it. */
    public static Loaded read(Path file) {
        AtomicFiles.Content content = AtomicFiles.read(file, MAX_BYTES);
        return switch (content.state()) {
            case MISSING -> new Loaded(new JsonObject(), null, null, true);
            case UNREADABLE -> new Loaded(new JsonObject(), null, content.problem(), false);
            case BROKEN -> new Loaded(new JsonObject(), null, content.problem(), true);
            case READ -> parse(content.text());
        };
    }

    private static Loaded parse(String text) {
        if (text.isBlank()) {
            return new Loaded(new JsonObject(), text, null, true);
        }
        try {
            JsonElement root = JsonParser.parseString(text);
            if (root.isJsonObject()) {
                return new Loaded(root.getAsJsonObject(), text, null, true);
            }
            return new Loaded(new JsonObject(), text, "expected { ... }", true);
        } catch (JsonParseException e) {
            return new Loaded(new JsonObject(), text, reason(e), true);
        }
    }

    /** The parser's message without its exception class, so the line number comes first. */
    private static String reason(Throwable e) {
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        String message = cause.getMessage();
        return message == null ? cause.toString() : message.lines().findFirst().orElse(message);
    }

    /** Moves a broken file to {@code .bak}. */
    public static void setAside(String modId, Path file, String problem) {
        try {
            Path backup = AtomicFiles.moveAside(file, ".bak");
            MycelLog.warnMod(modId, "Config file could not be used ({}); kept it as {} and restored defaults",
                    problem, backup.getFileName());
        } catch (IOException e) {
            MycelLog.warnMod(modId, "Config file could not be used ({}) nor moved aside: {}", problem, e.toString());
        }
    }

    /** Keeps a copy of the file next to it, so nothing that follows can lose its content. */
    public static void backUp(String modId, Path file, String suffix) {
        try {
            if (Files.exists(file)) {
                Path copy = AtomicFiles.copyAside(file, suffix);
                MycelLog.warnMod(modId, "Kept a copy of the config file as {}", copy.getFileName());
            }
        } catch (IOException e) {
            MycelLog.warnMod(modId, "Could not copy the config file {}: {}", file, e.toString());
        }
    }

    /** The text {@link #write} would put in the file. */
    public static String toText(JsonObject root) {
        return GSON.toJson(root);
    }

    /** Writes the file; returns whether it worked (failures are logged). */
    public static boolean write(String modId, Path file, String text) {
        try {
            AtomicFiles.write(file, text);
            return true;
        } catch (IOException | RuntimeException e) {
            MycelLog.warnMod(modId, "Could not write config file {}: {}", file, e.toString());
            return false;
        }
    }

    /** Schema version stored in the file, or {@code 1} when absent/unreadable. */
    public static int versionOf(JsonObject root) {
        try {
            if (root.has(VERSION_KEY) && root.get(VERSION_KEY).isJsonPrimitive()) {
                return Math.max(1, root.get(VERSION_KEY).getAsInt());
            }
        } catch (RuntimeException ignored) {
            // Fall through to 1.
        }
        return 1;
    }
}
