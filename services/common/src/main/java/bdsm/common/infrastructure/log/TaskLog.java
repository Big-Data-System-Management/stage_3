package bdsm.common.infrastructure.log;

import bdsm.common.architecture.model.TaskResult;
import bdsm.common.infrastructure.config.Config;

import java.util.function.Consumer;

public final class TaskLog {

    private static final long NANOS_PER_MS = 1_000_000;

    private final String prefix;
    private final Consumer<String> sink;

    public TaskLog(String node, String instance, String role, Consumer<String> sink) {
        this.prefix = "node=" + token(node) + " instance=" + token(instance) + " role=" + token(role);
        this.sink = sink;
    }

    public static TaskLog fromConfig(String serviceName) {
        return new TaskLog(Config.nodeId(), Config.instanceId(), Config.role(serviceName), System.out::println);
    }

    public void record(String task, Integer bookId, TaskResult result, long startNanos) {
        long ms = Math.max(0, (System.nanoTime() - startNanos) / NANOS_PER_MS);
        sink.accept(prefix + " task=" + token(task) + " book=" + (bookId == null ? "-" : bookId) + " result=" + result + " ms=" + ms);
    }

    private static String token(String value) {
        return value == null || value.isBlank() ? "-" : value.strip().replaceAll("\\s+", "_");
    }
}
