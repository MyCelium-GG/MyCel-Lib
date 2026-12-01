package my.celium.org.internal;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Internal: the file handling behind config and data files.
 *
 * <ul>
 *   <li>Writes go to a temp file, are flushed to the disk, then moved into place, so a crash or
 *       power cut leaves either the old or the new content, never half of it.</li>
 *   <li>Writers of the same file take turns, whichever thread or handle they come from.</li>
 *   <li>A file that could not be read is moved aside before anything replaces it; when that fails
 *       the write fails, so content nobody has seen is never overwritten.</li>
 * </ul>
 */
public final class AtomicFiles {
    /** What reading a file gave. */
    public enum State {
        /** There is no such file. */
        MISSING,
        /** The text was read. */
        READ,
        /** The content can never be used (too big, not UTF-8). */
        BROKEN,
        /** It could not be read right now (permissions, locked); it may be fine. */
        UNREADABLE
    }

    /** The outcome of {@link #read}: the text when {@link State#READ}, else the problem. */
    public record Content(State state, String text, String problem) {
    }

    private static final int MOVE_ATTEMPTS = 5;
    private static final Object[] LOCKS = new Object[64];
    private static final Set<Path> UNSEEN = ConcurrentHashMap.newKeySet();

    static {
        for (int i = 0; i < LOCKS.length; i++) {
            LOCKS[i] = new Object();
        }
    }

    private AtomicFiles() {
    }

    /** The lock every access to {@code path} goes through. */
    public static Object lock(Path path) {
        return LOCKS[Math.floorMod(key(path).hashCode(), LOCKS.length)];
    }

    /** Reads {@code path} as UTF-8 text of at most {@code maxBytes} bytes. Never throws. */
    public static Content read(Path path, long maxBytes) {
        synchronized (lock(path)) {
            if (Files.notExists(path)) {
                UNSEEN.remove(key(path));
                return new Content(State.MISSING, null, null);
            }
            try {
                if (Files.size(path) > maxBytes) {
                    return new Content(State.BROKEN, null, "larger than " + maxBytes + " bytes");
                }
                String text = Files.readString(path, StandardCharsets.UTF_8);
                UNSEEN.remove(key(path));
                return new Content(State.READ, text, null);
            } catch (CharacterCodingException e) {
                return new Content(State.BROKEN, null, "not valid UTF-8");
            } catch (IOException | RuntimeException e) {
                UNSEEN.add(key(path));
                return new Content(State.UNREADABLE, null, e.toString());
            }
        }
    }

    /** Replaces the content of {@code path}; on an exception the old content is still there. */
    public static void write(Path path, String text) throws IOException {
        synchronized (lock(path)) {
            Path target = Files.isSymbolicLink(path) && Files.exists(path) ? path.toRealPath() : path;
            Path parent = target.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (UNSEEN.contains(key(path)) && Files.exists(path)) {
                moveAside(path, ".broken");
            }
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            try {
                // A stream, not a channel: an interrupted thread must still be able to save.
                try (FileOutputStream out = new FileOutputStream(tmp.toFile())) {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                    out.getFD().sync();
                }
                replace(tmp, target);
                UNSEEN.remove(key(path));
            } catch (IOException | RuntimeException e) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // Harmless; the next write replaces it.
                }
                throw e;
            }
        }
    }

    /** Moves {@code path} to a free name ending in {@code suffix}; until that worked, nothing may replace it. */
    public static Path moveAside(Path path, String suffix) throws IOException {
        synchronized (lock(path)) {
            UNSEEN.add(key(path));
            Path target = freeName(path, suffix);
            Files.move(path, target);
            UNSEEN.remove(key(path));
            return target;
        }
    }

    /**
     * Copies {@code path} to a free name ending in {@code suffix}. Returns the existing copy when there
     * already is one with the same content.
     */
    public static Path copyAside(Path path, String suffix) throws IOException {
        synchronized (lock(path)) {
            Path folder = path.toAbsolutePath().getParent();
            String prefix = path.getFileName() + suffix;
            try (var siblings = Files.newDirectoryStream(folder,
                    entry -> entry.getFileName().toString().startsWith(prefix) && Files.isRegularFile(entry))) {
                for (Path existing : siblings) {
                    if (Files.mismatch(path, existing) < 0) {
                        return existing;
                    }
                }
            }
            Path target = freeName(path, suffix);
            Files.copy(path, target);
            return target;
        }
    }

    private static Path freeName(Path path, String suffix) {
        Path target = path.resolveSibling(path.getFileName() + suffix);
        long stamp = System.currentTimeMillis();
        while (Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            target = path.resolveSibling(path.getFileName() + suffix + "-" + stamp++);
        }
        return target;
    }

    /** Virus scanners and indexers on Windows hold files open for a moment; try again before giving up. */
    private static void replace(Path tmp, Path target) throws IOException {
        long wait = 10;
        for (int attempt = 1;; attempt++) {
            try {
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
                return;
            } catch (AccessDeniedException e) {
                if (attempt == MOVE_ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                wait *= 2;
            }
        }
    }

    private static Path key(Path path) {
        return path.toAbsolutePath().normalize();
    }
}
