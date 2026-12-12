package bdsm.common.infrastructure.adapters.http;

import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.ports.ReadinessCheck;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class ReadinessProbe {

    private final List<ReadinessCheck> checks;
    private final List<Future<Readiness>> running;
    private final long timeoutMs;
    private final ExecutorService executor = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "readiness-check");
        thread.setDaemon(true);
        return thread;
    });

    ReadinessProbe(List<ReadinessCheck> checks, Duration timeout) {
        this.checks = List.copyOf(checks);
        this.running = new ArrayList<>(checks.size());
        for (int i = 0; i < checks.size(); i++) running.add(null);
        this.timeoutMs = timeout.toMillis();
    }

    Readiness run() {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int i = 0; i < checks.size(); i++) {
            Readiness result = run(i);
            data.putAll(result.data());
            if (!result.ready()) return new Readiness(false, result.reason(), data);
        }
        return new Readiness(true, Readiness.ok().reason(), data);
    }

    private Readiness run(int i) {
        ReadinessCheck check = checks.get(i);
        try {
            Readiness result = start(i).get(timeoutMs, TimeUnit.MILLISECONDS);
            return result == null ? Readiness.notReady(check.name() + " check gave no result") : result;
        } catch (TimeoutException e) {
            return Readiness.notReady(check.name() + " check did not answer in " + timeoutMs + " ms");
        } catch (ExecutionException e) {
            return Readiness.notReady(check.name() + " check failed: " + e.getCause().getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Readiness.notReady(check.name() + " check was interrupted");
        }
    }

    private synchronized Future<Readiness> start(int i) {
        Future<Readiness> current = running.get(i);
        if (current == null || current.isDone()) {
            current = executor.submit(checks.get(i)::check);
            running.set(i, current);
        }
        return current;
    }
}
