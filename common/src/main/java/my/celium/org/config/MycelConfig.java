package my.celium.org.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import my.celium.org.internal.JsonConfigStore;
import my.celium.org.logging.MycelLog;
import my.celium.org.metadata.ModMetadata;

/**
 * Live handle for one mod's configuration, backed by {@code config/<modid>.json}.
 *
 * <p>Obtained once via {@link ConfigBuilder#build()}. Values are read through
 * the {@link ConfigValue} instances returned by the builder; this handle adds
 * lifecycle operations: {@link #save()}, {@link #reload()} / {@link #tryReload()},
 * {@link #edit(Runnable)}, {@link #resetAll()} and category introspection for
 * the config screen.
 *
 * <pre>{@code
 * // Several changes, one save:
 * CONFIG.edit(() -> {
 *     RANGE.set(16);
 *     ENABLED.set(true);
 * });
 *
 * // Re-read the file and say why when it cannot be used:
 * String problem = CONFIG.tryReload();
 * if (problem != null) {
 *     CommandHelper.failure(source, Component.literal("Could not read the config: " + problem));
 * }
 * }</pre>
 *
 * <p>The file is only rewritten when something changed, and entries in it that
 * this config does not know are kept. A broken file is never silently replaced:
 * at startup it is moved to {@code .bak} and the defaults apply; on
 * {@link #reload()} a copy is kept as {@code .bak} and the current values stay.
 */
public final class MycelConfig {
    private final ModMetadata metadata;
    private final List<ConfigValue<?>> values;
    private final int schemaVersion;
    private final Map<Integer, Consumer<JsonObject>> migrations;
    private final Path file;
    /** The file's content as last read: source of the entries this config does not know. */
    private JsonObject unknown = new JsonObject();
    private int writtenVersion;
    private boolean dirty;
    /** How many {@link #edit} calls are running; saving waits for the last one. */
    private int edits;

    MycelConfig(ModMetadata metadata, List<ConfigValue<?>> values, int schemaVersion,
            Map<Integer, Consumer<JsonObject>> migrations) {
        this.metadata = metadata;
        this.values = values;
        this.schemaVersion = schemaVersion;
        this.writtenVersion = schemaVersion;
        this.migrations = migrations;
        this.file = JsonConfigStore.fileFor(metadata.id());
        for (ConfigValue<?> value : values) {
            value.attach(this);
        }
    }

    /**
     * The mod this config belongs to.
     *
     * @return its metadata
     */
    public ModMetadata metadata() {
        return metadata;
    }

    /**
     * The owning mod's id, also the file name ({@code config/<modid>.json}).
     *
     * @return the mod id
     */
    public String modId() {
        return metadata.id();
    }

    /**
     * All values in declaration order.
     *
     * @return an unmodifiable list
     */
    public List<ConfigValue<?>> values() {
        return Collections.unmodifiableList(values);
    }

    /**
     * Distinct categories in first-use order (root {@code ""} first when present).
     *
     * @return an unmodifiable list
     */
    public List<String> categories() {
        List<String> result = new ArrayList<>();
        for (ConfigValue<?> value : values) {
            if (!result.contains(value.category())) {
                result.add(value.category());
            }
        }
        result.sort((a, b) -> a.isEmpty() ? -1 : b.isEmpty() ? 1 : a.compareTo(b));
        return Collections.unmodifiableList(result);
    }

    /**
     * Values of one category in declaration order.
     *
     * @param category the category, {@code ""} for the root level
     * @return an unmodifiable list, empty for an unknown category
     */
    public List<ConfigValue<?>> valuesIn(String category) {
        List<ConfigValue<?>> result = new ArrayList<>();
        for (ConfigValue<?> value : values) {
            if (Objects.equals(value.category(), category)) {
                result.add(value);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Finds a value by path ({@code "key"} or {@code "category.key"}).
     *
     * @param path the path, case-insensitive
     * @return the value, or {@code null} when nothing (or ambiguous bare key) matches
     * @see ConfigStrings#find(MycelConfig, String)
     */
    public ConfigValue<?> find(String path) {
        return ConfigStrings.find(this, path);
    }

    /**
     * The JSON file this config is saved in.
     *
     * @return the file path
     */
    public Path file() {
        return file;
    }

    /**
     * The schema version set with {@link ConfigBuilder#schemaVersion(int)}.
     *
     * @return the version, {@code 1} by default
     */
    public int schemaVersion() {
        return schemaVersion;
    }

    /**
     * Writes the file when anything changed since the last save/load. Entries in the file that this
     * config does not know (from a newer version, or a typo) are kept. When writing fails, the next
     * save tries again.
     */
    public synchronized void save() {
        if (dirty && JsonConfigStore.write(metadata.id(), file, JsonConfigStore.toText(toJson()))) {
            dirty = false;
        }
    }

    /**
     * Re-reads the file; values that changed fire their listeners. A file that cannot be used is
     * left for you to fix (with a copy kept as {@code .bak}) and the current values stay.
     *
     * @see #tryReload()
     */
    public void reload() {
        tryReload();
    }

    /**
     * Like {@link #reload()}, and says whether it worked.
     *
     * @return {@code null} when the file was read, else why it could not be used
     * @since 1.8.0
     */
    public String tryReload() {
        List<Runnable> changes = new ArrayList<>();
        synchronized (this) {
            JsonConfigStore.Loaded loaded = JsonConfigStore.read(file);
            if (!loaded.ok()) {
                MycelLog.warnMod(metadata.id(), "Config file could not be used, keeping the current settings: {}",
                        loaded.problem());
                if (loaded.usable()) {
                    JsonConfigStore.backUp(metadata.id(), file, ".bak");
                }
                return loaded.problem();
            }
            Map<ConfigValue<?>, Object> before = new LinkedHashMap<>();
            for (ConfigValue<?> value : values) {
                before.put(value, value.get());
            }
            applyRoot(loaded.root());
            dirty = false;
            before.forEach((value, old) -> {
                if (!Objects.equals(old, value.get())) {
                    changes.add(value::fireChanged);
                }
            });
        }
        // Outside the lock: listeners run mod code.
        changes.forEach(Runnable::run);
        return null;
    }

    /** Resets every value to its default and saves. */
    public void resetAll() {
        edit(() -> {
            for (ConfigValue<?> value : values) {
                value.reset();
            }
        });
    }

    /**
     * Runs several changes and saves once at the end, instead of after each of them.
     *
     * @param changes sets the values
     * @since 1.8.0
     */
    public void edit(Runnable changes) {
        Objects.requireNonNull(changes, "changes");
        synchronized (this) {
            edits++;
        }
        try {
            changes.run();
        } finally {
            synchronized (this) {
                edits--;
                if (edits == 0) {
                    save();
                }
            }
        }
    }

    /**
     * Returns {@code true} when every value holds its default.
     *
     * @return whether nothing was changed
     */
    public boolean isDefault() {
        for (ConfigValue<?> value : values) {
            if (!value.isDefault()) {
                return false;
            }
        }
        return true;
    }

    synchronized void load() {
        JsonConfigStore.Loaded loaded = JsonConfigStore.read(file);
        if (!loaded.ok()) {
            if (!loaded.usable()) {
                MycelLog.warnMod(metadata.id(), "Could not read the config file, using defaults for now: {}",
                        loaded.problem());
                return;
            }
            JsonConfigStore.setAside(metadata.id(), file, loaded.problem());
        }
        applyRoot(loaded.root());
        // Persist so new defaults/migrations land on disk, but leave an up-to-date file untouched.
        dirty = !loaded.ok() || !JsonConfigStore.toText(toJson()).equals(loaded.text());
        save();
    }

    private void applyRoot(JsonObject root) {
        int fileVersion = JsonConfigStore.versionOf(root);
        if (fileVersion > schemaVersion) {
            MycelLog.warnMod(metadata.id(),
                    "Config file is newer (v{}) than this version understands (v{}); keeping readable values",
                    fileVersion, schemaVersion);
            String suffix = ".v" + fileVersion + ".bak";
            if (Files.notExists(file.resolveSibling(file.getFileName() + suffix))) {
                JsonConfigStore.backUp(metadata.id(), file, suffix);
            }
        } else {
            boolean backedUp = false;
            for (int from = fileVersion; from < schemaVersion; from++) {
                Consumer<JsonObject> migration = migrations.get(from);
                if (migration == null) {
                    continue;
                }
                JsonObject attempt = root.deepCopy();
                try {
                    migration.accept(attempt);
                    root = attempt;
                } catch (RuntimeException | LinkageError e) {
                    // Continue from the untouched content, and keep the old file: saving moves on.
                    MycelLog.warnMod(metadata.id(), "Config migration v{} -> v{} failed", from, from + 1, e);
                    if (!backedUp) {
                        JsonConfigStore.backUp(metadata.id(), file, ".bak");
                        backedUp = true;
                    }
                }
            }
        }
        unknown = root.deepCopy();
        writtenVersion = Math.max(schemaVersion, fileVersion);
        for (ConfigValue<?> value : values) {
            JsonObject section = value.category().isEmpty() ? root : sectionOf(root, value.category());
            value.loadRaw(section == null ? null : section.get(value.key()));
        }
    }

    /** Known values in declaration order, then whatever else the file held. */
    private JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty(JsonConfigStore.VERSION_KEY, writtenVersion);
        for (ConfigValue<?> value : values) {
            if (value.category().isEmpty()) {
                root.add(value.key(), value.saveRaw());
                continue;
            }
            JsonObject section = sectionOf(root, value.category());
            if (section == null) {
                section = new JsonObject();
                root.add(value.category(), section);
            }
            section.add(value.key(), value.saveRaw());
        }
        for (Map.Entry<String, JsonElement> entry : unknown.entrySet()) {
            JsonObject section = sectionOf(root, entry.getKey());
            if (!root.has(entry.getKey())) {
                root.add(entry.getKey(), entry.getValue().deepCopy());
            } else if (section != null && entry.getValue().isJsonObject()) {
                for (Map.Entry<String, JsonElement> inner : entry.getValue().getAsJsonObject().entrySet()) {
                    if (!section.has(inner.getKey())) {
                        section.add(inner.getKey(), inner.getValue().deepCopy());
                    }
                }
            }
        }
        return root;
    }

    private static JsonObject sectionOf(JsonObject root, String category) {
        JsonElement section = root.get(category);
        return section != null && section.isJsonObject() ? section.getAsJsonObject() : null;
    }

    void markDirty() {
        // Configs are tiny; save eagerly so crashes never lose settings.
        // IO failure must never break gameplay, so save() swallows into a warning.
        try {
            synchronized (this) {
                dirty = true;
                if (edits == 0) {
                    save();
                }
            }
        } catch (RuntimeException e) {
            MycelLog.warnMod(metadata.id(), "Failed to save config", e);
        }
    }
}
