package bdsm.search.infrastructure.adapters.scheduler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplicaTickerTest {

    @Test
    @Timeout(10)
    void runsTheStepRepeatedlyAndKeepsGoingAfterAFailure() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch threeCalls = new CountDownLatch(3);

        try (ReplicaTicker ticker = new ReplicaTicker(() -> {
            threeCalls.countDown();
            if (calls.incrementAndGet() == 1) throw new IllegalStateException("snapshot store unavailable");
        }, 10)) {
            ticker.start();

            assertTrue(threeCalls.await(5, TimeUnit.SECONDS));
        }
    }
}
