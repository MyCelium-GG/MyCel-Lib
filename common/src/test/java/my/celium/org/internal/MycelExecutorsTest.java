package my.celium.org.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

class MycelExecutorsTest {
    @Test
    void drainWaitsButNeverInterruptsAndThePoolLivesOn() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        MycelExecutors.run(() -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                interrupted.set(true);
            }
        });
        assertFalse(MycelExecutors.drain(50));
        release.countDown();
        assertTrue(MycelExecutors.drain(5_000));
        assertFalse(interrupted.get());
        CountDownLatch again = new CountDownLatch(1);
        MycelExecutors.run(again::countDown);
        assertTrue(again.await(5, TimeUnit.SECONDS));
    }

    @Test
    void throwingTasksCountAsFinished() {
        MycelExecutors.run(() -> {
            throw new IllegalStateException("boom");
        });
        assertTrue(MycelExecutors.drain(5_000));
        assertEquals(true, MycelExecutors.drain(0));
    }
}
