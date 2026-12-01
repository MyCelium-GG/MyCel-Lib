package my.celium.org.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicFilesTest {
    @Test
    void concurrentWritersNeverMix(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("data.json");
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<?>> jobs = new java.util.ArrayList<>();
            for (int t = 0; t < 8; t++) {
                String text = String.valueOf((char) ('a' + t)).repeat(50_000);
                jobs.add(pool.submit(() -> {
                    for (int i = 0; i < 10; i++) {
                        AtomicFiles.write(file, text);
                        String seen = AtomicFiles.read(file, 1 << 20).text();
                        assertEquals(50_000, seen.length());
                        assertEquals(1, seen.chars().distinct().count());
                    }
                    return null;
                }));
            }
            for (Future<?> job : jobs) {
                job.get();
            }
        }
        assertFalse(Files.exists(dir.resolve("data.json.tmp")));
    }

    @Test
    void anInterruptedThreadCanStillSave(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("data.json");
        Thread.currentThread().interrupt();
        try {
            AtomicFiles.write(file, "saved");
        } finally {
            assertTrue(Thread.interrupted());
        }
        assertEquals("saved", Files.readString(file));
    }

    @Test
    void symlinkedFilesStayLinks(@TempDir Path dir) throws Exception {
        Path real = Files.writeString(Files.createDirectory(dir.resolve("real")).resolve("data.json"), "old");
        Path link = dir.resolve("data.json");
        try {
            Files.createSymbolicLink(link, real);
        } catch (IOException | UnsupportedOperationException e) {
            Assumptions.abort("no symlinks here");
        }
        AtomicFiles.write(link, "new");
        assertTrue(Files.isSymbolicLink(link));
        assertEquals("new", Files.readString(real));
    }

    @Test
    void unreadableContentIsMovedAsideNotOverwritten(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("data.json"), "precious");
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
        } catch (UnsupportedOperationException e) {
            Assumptions.abort("no POSIX permissions here");
        }
        Assumptions.assumeFalse(Files.isReadable(file), "running as root");
        assertEquals(AtomicFiles.State.UNREADABLE, AtomicFiles.read(file, 1000).state());
        AtomicFiles.write(file, "new");
        assertEquals("new", Files.readString(file));
        Path kept = dir.resolve("data.json.broken");
        Files.setPosixFilePermissions(kept, PosixFilePermissions.fromString("rw-------"));
        assertEquals("precious", Files.readString(kept));
    }

    @Test
    void asideNamesNeverCollide(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("data.json");
        for (int i = 0; i < 5; i++) {
            Files.writeString(file, "broken " + i);
            AtomicFiles.moveAside(file, ".broken");
        }
        try (var listing = Files.list(dir)) {
            assertEquals(5, listing.count());
        }
    }
}
