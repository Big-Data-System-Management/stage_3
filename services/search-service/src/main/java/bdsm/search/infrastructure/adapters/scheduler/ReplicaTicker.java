package bdsm.search.infrastructure.adapters.scheduler;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class ReplicaTicker implements AutoCloseable {

    @FunctionalInterface
    public interface Step {
        void run() throws Exception;
    }

    private final Step step;
    private final long periodMs;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "replica-ticker");
        thread.setDaemon(true);
        return thread;
    });

    public ReplicaTicker(Step step, long periodMs) {
        this.step = step;
        this.periodMs = periodMs;
    }

    public void start() {
        executor.scheduleWithFixedDelay(this::runOnce, 0, periodMs, TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }

    private void runOnce() {
        try {
            step.run();
        } catch (Exception e) {
            System.err.println("[Search] Replica tick failed, it is retried on the next tick: " + e.getMessage());
        }
    }
}
