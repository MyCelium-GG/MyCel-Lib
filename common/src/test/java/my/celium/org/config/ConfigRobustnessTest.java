package my.celium.org.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonParser;

import my.celium.org.TestPlatform;
import my.celium.org.internal.ConfigEdits;
import my.celium.org.internal.PlatformHolder;
import my.celium.org.metadata.ModMetadata;

class ConfigRobustnessTest {
    enum Mode {
        FAST("Quick"),
        SLOW("Relaxed");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final AtomicInteger IDS = new AtomicInteger();

    @TempDir
    Path dir;

    private String id;
    private Path file;
    private ConfigBuilder builder;

    @BeforeEach
    void setUp() {
        PlatformHolder.setForTesting(new TestPlatform(dir));
        id = "robust" + IDS.incrementAndGet();
        file = dir.resolve(id + ".json");
        builder = new ConfigBuilder(ModMetadata.builder(id, "Robust", "1.0.0").build());
    }

    private Path sibling(String suffix) {
        return file.resolveSibling(file.getFileName() + suffix);
    }

    @Test
    void reloadTellsListeners() throws IOException {
        ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "d");
        ConfigValue<Boolean> same = builder.booleanValue("same", true, "d");
        MycelConfig config = builder.build();
        List<Object> seen = new ArrayList<>();
        size.onChange(seen::add);
        same.onChange(seen::add);
        Files.writeString(file, "{\"size\": 7, \"same\": true}");
        assertNull(config.tryReload());
        assertEquals(List.<Object>of(7), seen);
    }

    @Test
    void reloadOfABrokenFileKeepsTheCurrentValuesAndTheFile() throws IOException {
        ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "d");
        MycelConfig config = builder.build();
        size.set(9);
        Files.writeString(file, "{\"size\": 3,,}");
        assertNotNull(config.tryReload());
        assertEquals(9, size.get());
        assertEquals("{\"size\": 3,,}", Files.readString(file));
        size.set(8);
        assertEquals("{\"size\": 3,,}", Files.readString(sibling(".bak")));
    }

    @Test
    void hugeNumbersAreClampedNotWrapped() throws IOException {
        Files.writeString(file, "{\"i\": 99999999999, \"j\": -1e400, \"l\": 1e30, \"k\": 3.9, \"t\": \"12\"}");
        ConfigValue<Integer> i = builder.intValue("i", 5, 1, 10, "d");
        ConfigValue<Integer> j = builder.intValue("j", 5, 1, 10, "d");
        ConfigValue<Long> l = builder.longValue("l", 5, 1, Long.MAX_VALUE, "d");
        ConfigValue<Integer> k = builder.intValue("k", 5, 1, 10, "d");
        ConfigValue<Integer> t = builder.intValue("t", 5, 1, 20, "d");
        builder.build();
        assertEquals(10, i.get());
        assertEquals(1, j.get());
        assertEquals(Long.MAX_VALUE, l.get());
        assertEquals(3, k.get());
        assertEquals(12, t.get());
    }

    @Test
    void oversizeFilesAreKept() throws IOException {
        String big = "{\"size\": 3, \"pad\": \"" + "x".repeat(1024 * 1024) + "\"}";
        Files.writeString(file, big);
        builder.intValue("size", 5, 1, 10, "d");
        builder.build();
        assertEquals(big, Files.readString(sibling(".bak")));
    }

    @Test
    void secondBackupDoesNotReplaceTheFirst() throws IOException {
        Files.writeString(sibling(".bak"), "first");
        Files.writeString(file, "broken{{{");
        builder.intValue("size", 5, 1, 10, "d");
        builder.build();
        assertEquals("first", Files.readString(sibling(".bak")));
        try (var listing = Files.list(dir)) {
            assertEquals(2, listing.filter(p -> p.getFileName().toString().startsWith(id + ".json.bak")).count());
        }
    }

    @Test
    void unknownEntriesSurviveSaving() throws IOException {
        Files.writeString(file, "{\"_note\": \"mine\", \"group\": {\"later\": 4, \"size\": 3}}");
        ConfigValue<Integer> size = builder.category("group").intValue("size", 5, 1, 10, "d");
        builder.build();
        size.set(6);
        var root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("mine", root.get("_note").getAsString());
        assertEquals(4, root.getAsJsonObject("group").get("later").getAsInt());
        assertEquals(6, root.getAsJsonObject("group").get("size").getAsInt());
    }

    @Test
    void newerFilesKeepTheirVersionAndACopy() throws IOException {
        String newer = "{\"mycel_config_version\": 3, \"size\": 900}";
        Files.writeString(file, newer);
        builder.schemaVersion(2).intValue("size", 5, 1, 10, "d");
        builder.build();
        assertEquals(newer, Files.readString(sibling(".v3.bak")));
        assertTrue(Files.readString(file).contains("\"mycel_config_version\": 3"));
    }

    @Test
    void failedMigrationKeepsTheOldFileAndItsValues() throws IOException {
        String old = "{\"size\": 7}";
        Files.writeString(file, old);
        builder.schemaVersion(2).migrate(1, root -> {
            root.remove("size");
            throw new IllegalStateException("boom");
        });
        ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "d");
        builder.build();
        assertEquals(7, size.get());
        assertEquals(old, Files.readString(sibling(".bak")));
    }

    @Test
    void upToDateFilesAreNotRewritten() throws IOException {
        builder.intValue("size", 5, 1, 10, "d");
        builder.build();
        FileTime old = FileTime.fromMillis(1_000_000);
        Files.setLastModifiedTime(file, old);
        MycelConfig again = new MycelConfig(ModMetadata.builder(id, "Robust", "1.0.0").build(),
                List.of(new ConfigValue.IntegerValue("", "size", 5, 1, 10, "d")), 1, new java.util.LinkedHashMap<>());
        again.load();
        assertEquals(old, Files.getLastModifiedTime(file));
    }

    @Test
    void aFailedSaveIsTriedAgain() throws IOException {
        ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "d");
        MycelConfig config = builder.build();
        // A folder where the temp file goes makes writing fail.
        Path block = Files.createDirectory(sibling(".tmp"));
        Files.writeString(block.resolve("x"), "x");
        size.set(9);
        assertFalse(Files.readString(file).contains("9"));
        Files.delete(block.resolve("x"));
        Files.delete(block);
        config.save();
        assertTrue(Files.readString(file).contains("\"size\": 9"));
    }

    @Test
    void editSavesOnceAndAlsoAfterAnException() throws IOException {
        ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "d");
        MycelConfig config = builder.build();
        String before = Files.readString(file);
        try {
            config.edit(() -> {
                size.set(6);
                try {
                    assertEquals(before, Files.readString(file));
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
                throw new IllegalStateException("boom");
            });
        } catch (IllegalStateException expected) {
            // the change made before it counts
        }
        assertTrue(Files.readString(file).contains("\"size\": 6"));
    }

    @Test
    void listenersFailingWithErrorsDoNotBreakTheRest() {
        ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "d");
        builder.build();
        List<Integer> seen = new ArrayList<>();
        size.onChange(v -> {
            throw new NoSuchMethodError("gone");
        });
        size.onChange(seen::add);
        size.set(6);
        assertEquals(List.of(6), seen);
    }

    @Test
    void enumsWithLabelsWorkByNameAndLabel() {
        ConfigValue<Mode> mode = builder.enumValue("mode", Mode.class, Mode.FAST, "d");
        builder.build();
        ConfigStrings.parseAndSet(mode, "relaxed");
        assertEquals(Mode.SLOW, mode.get());
        ConfigStrings.parseAndSet(mode, "FAST");
        assertEquals(Mode.FAST, mode.get());
    }

    @Test
    void listsTolerateOddEntries() throws IOException {
        Files.writeString(file, "{\"a\": [\"x\", null, {}, 3], \"b\": \"single\"}");
        ConfigValue<List<String>> a = builder.stringListValue("a", List.of(), "d");
        ConfigValue<List<String>> b = builder.stringListValue("b", List.of(), "d");
        builder.build();
        assertEquals(List.of("x", "3"), a.get());
        assertEquals(List.of("single"), b.get());
    }

    @Test
    void screenEditsWaitForApplyAndLeaveUntouchedValuesAlone() {
        ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "d");
        ConfigValue<List<String>> list = builder.stringListValue("list", List.of("a, with comma"), "d");
        ConfigValue<String> text = builder.stringValue("text", " spaced ", "d");
        MycelConfig config = builder.build();
        ConfigEdits edits = new ConfigEdits(config);

        assertNotNull(edits.type(size, "11"));
        assertFalse(edits.valid());
        assertFalse(edits.apply());
        assertEquals("11", edits.text(size));
        assertEquals("not a number", edits.type(size, "abc"));
        assertNull(edits.type(size, " 8 "));
        assertNull(edits.type(list, edits.text(list)));
        assertNull(edits.type(text, edits.text(text)));
        assertEquals(5, size.get());
        assertTrue(edits.apply());
        assertEquals(8, size.get());
        assertEquals(List.of("a, with comma"), list.get());
        assertEquals(" spaced ", text.get());

        edits.resetToDefaults();
        assertEquals(8, size.get());
        assertEquals("5", edits.text(size));
        assertTrue(edits.apply());
        assertEquals(5, size.get());
    }

    @Test
    void oneSettingCanBeResetWithoutTouchingTheOthers() {
        ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "d");
        builder.category("other");
        ConfigValue<Integer> count = builder.intValue("count", 3, 1, 10, "d");
        MycelConfig config = builder.build();
        size.set(7);
        ConfigEdits edits = new ConfigEdits(config);
        assertFalse(edits.isDefault(size));
        assertTrue(edits.isDefault(count));

        edits.type(count, "oops");
        assertFalse(edits.isDefault(count));
        assertTrue(edits.valid(""));
        assertFalse(edits.valid("other"));

        edits.reset(count);
        assertTrue(edits.valid("other"));
        assertTrue(edits.isDefault(count));
        edits.reset(size);
        assertTrue(edits.isDefault(size));
        assertEquals(7, size.get());
        assertTrue(edits.apply());
        assertEquals(5, size.get());
    }

    @Test
    void reloadingABrokenFileAgainMakesNoMoreCopies() throws IOException {
        builder.intValue("size", 5, 1, 10, "d");
        MycelConfig config = builder.build();
        Files.writeString(file, "{oops");
        for (int i = 0; i < 5; i++) {
            assertNotNull(config.tryReload());
        }
        try (var listing = Files.list(dir)) {
            assertEquals(1, listing.filter(p -> p.getFileName().toString().startsWith(id + ".json.bak")).count());
        }
    }
}
