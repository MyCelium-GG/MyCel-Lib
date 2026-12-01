package my.celium.org;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonParser;

import my.celium.org.config.ConfigBuilder;
import my.celium.org.config.ConfigValue;
import my.celium.org.config.MycelConfig;
import my.celium.org.data.MycelDataFile;
import my.celium.org.diag.MycelDump;
import my.celium.org.internal.PlatformHolder;
import my.celium.org.metadata.ModMetadata;
import my.celium.org.translation.ModLang;

/** Random input, same seed every run: whatever is in a file or a message, nothing may throw. */
class FuzzTest {
    private static final String[] PIECES = {"{", "}", "[", "]", ":", ",", "\"", "\\", "null", "true", "1e999999999", "-0",
        "99999999999999999999", "\"size\"", "\"list\"", "\"mode\"", "\"group\"", "\"on\"", "\"ratio\"", "NaN", "\u0000",
        "\ud83d", "﻿", "/*", "//", "\n", "3.7", "\"mycel_config_version\"", "'", "%", "%1$s", "%s", "é"};

    enum Mode { A, B }

    private static String random(Random random, int length) {
        StringBuilder out = new StringBuilder();
        for (int i = random.nextInt(length); i > 0; i--) {
            out.append(PIECES[random.nextInt(PIECES.length)]);
        }
        return out.toString();
    }

    /** Valid JSON whose values have the wrong types. */
    private static String shuffled(Random random) {
        String[] values = {"1", "-1e400", "1e-999999", "true", "\"x\"", "\"\"", "null", "[]", "[1]", "[[]]", "{}", "{\"size\":[]}", "\"NaN\"", "\"Infinity\""};
        StringBuilder out = new StringBuilder("{\"mycel_config_version\":").append(values[random.nextInt(values.length)]);
        for (String key : new String[] {"on", "size", "big", "ratio", "text", "mode", "list", "group"}) {
            out.append(",\"").append(key).append("\":").append(values[random.nextInt(values.length)]);
        }
        return out.append('}').toString();
    }

    @Test
    void configFilesWithAnyContentLoadAndStayUsable(@TempDir Path dir) throws Exception {
        PlatformHolder.setForTesting(new TestPlatform(dir));
        Random random = new Random(1);
        for (int i = 0; i < 400; i++) {
            String id = "fuzz" + i;
            Path file = dir.resolve(id + ".json");
            String text = i % 2 == 0 ? shuffled(random) : random(random, 40);
            Files.write(file, text.getBytes(StandardCharsets.UTF_8));
            ConfigBuilder builder = new ConfigBuilder(ModMetadata.builder(id, "F", "1").build());
            builder.booleanValue("on", true, "");
            ConfigValue<Integer> size = builder.intValue("size", 5, 1, 10, "");
            builder.longValue("big", 5, 1, 10, "");
            ConfigValue<Double> ratio = builder.doubleValue("ratio", .5, 0, 1, "");
            builder.stringValue("text", "a", 3, "");
            builder.enumValue("mode", Mode.class, Mode.A, "");
            builder.stringListValue("list", List.of(), "");
            builder.category("group").intValue("size", 5, 1, 10, "");
            MycelConfig config = builder.build();
            assertTrue(size.get() >= 1 && size.get() <= 10, text);
            assertTrue(ratio.get() >= 0 && ratio.get() <= 1, text);
            size.set(size.get() == 7 ? 8 : 7);
            int expected = size.get();
            assertTrue(JsonParser.parseString(Files.readString(file)).isJsonObject(), text);
            Files.writeString(file, Files.readString(file));
            config.tryReload();
            assertEquals(expected, size.get(), text);
        }
    }

    @Test
    void dataFilesWithAnyContentGiveAnObject(@TempDir Path dir) throws Exception {
        Random random = new Random(2);
        ModMetadata mod = ModMetadata.builder("fuzzdata", "F", "1").build();
        for (int i = 0; i < 300; i++) {
            byte[] bytes = new byte[random.nextInt(60)];
            random.nextBytes(bytes);
            Path file = Files.write(dir.resolve("d" + i), i % 2 == 0 ? bytes : random(random, 40).getBytes(StandardCharsets.UTF_8));
            assertNotNull(MycelDataFile.at(mod, file).readObject());
            assertTrue(MycelDataFile.at(mod, file).write(List.of(i)));
        }
        String deep = "[".repeat(100_000);
        Path file = Files.writeString(dir.resolve("deep"), deep);
        assertNotNull(MycelDataFile.at(mod, file).readObject());
        assertEquals(deep, Files.readString(dir.resolve("deep.broken")));
    }

    @Test
    void messagesAndReportsWithAnyContent() {
        Random random = new Random(3);
        for (int i = 0; i < 2000; i++) {
            String text = random(random, 30);
            ModLang.format(text, "a", null, 3);
            ModLang.component(text, "a", null, 3);
            MycelDump.redact(text);
        }
    }

    @Test
    void redactingAFullLogIsFast() {
        for (String line : new String[] {"a:b:c:d:e:f:", "1.2.3.", "/home/", "token ", "::", "eyJaaaaaaaaaa.", "[12:34:56] [Server thread/INFO]: hello\n"}) {
            String log = line.repeat(512 * 1024 / line.length());
            assertTimeout(Duration.ofSeconds(2), () -> MycelDump.redact(log), line);
        }
    }

    @Test
    void changingSavingAndReloadingAtOnce(@TempDir Path dir) throws Exception {
        PlatformHolder.setForTesting(new TestPlatform(dir));
        ConfigBuilder builder = new ConfigBuilder(ModMetadata.builder("fuzzthreads", "F", "1").build());
        ConfigValue<Integer> a = builder.intValue("a", 0, 0, 1000, "");
        ConfigValue<Integer> b = builder.intValue("b", 0, 0, 1000, "");
        MycelConfig config = builder.build();
        // Listeners that touch the config again are where locks would cross.
        a.onChange(value -> b.set(value));
        b.onChange(value -> config.save());
        assertTimeout(Duration.ofSeconds(60), () -> {
            try (ExecutorService pool = Executors.newFixedThreadPool(6)) {
                List<Future<?>> jobs = new java.util.ArrayList<>();
                for (int t = 0; t < 6; t++) {
                    int thread = t;
                    jobs.add(pool.submit(() -> {
                        for (int i = 0; i < 30; i++) {
                            switch (thread % 3) {
                                case 0 -> a.set(thread * 100 + i);
                                case 1 -> config.tryReload();
                                default -> config.edit(() -> b.set((b.get() + 1) % 1000));
                            }
                        }
                    }));
                }
                for (Future<?> job : jobs) {
                    job.get();
                }
            }
        });
        config.edit(() -> a.set(a.get() == 1 ? 2 : 1));
        var root = JsonParser.parseString(Files.readString(config.file())).getAsJsonObject();
        assertEquals(a.get(), root.get("a").getAsInt());
        assertEquals(b.get(), root.get("b").getAsInt());
    }
}
