package my.celium.org.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class GuardTest {
    @AfterEach
    void reset() {
        Guard.resetForTesting();
    }

    @Test
    void containsExceptionsAndLinkageErrors() {
        assertTrue(Guard.run("ok", () -> { }));
        assertFalse(Guard.run("exception", () -> {
            throw new IllegalStateException("boom");
        }));
        assertFalse(Guard.run("other Minecraft version", () -> {
            throw new NoSuchMethodError("gone");
        }));
    }

    @Test
    void passesOnAFailingJvm() {
        assertThrows(OutOfMemoryError.class, () -> Guard.run("fatal", () -> {
            throw new OutOfMemoryError("test");
        }));
    }

    @Test
    void repeatsAreCountedNotLogged() {
        long[] now = {0};
        Guard.clock = () -> now[0];
        RuntimeException error = new RuntimeException("every tick");
        assertEquals(0, Guard.admit("task", error));
        for (int i = 0; i < 100; i++) {
            assertEquals(-1, Guard.admit("task", error));
        }
        assertEquals(0, Guard.admit("another task", error));
        now[0] = 60_000;
        assertEquals(101, Guard.admit("task", error));
        assertEquals(-1, Guard.admit("task", error));
    }
}
