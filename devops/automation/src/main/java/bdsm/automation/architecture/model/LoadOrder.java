package bdsm.automation.architecture.model;

public record LoadOrder(String runId, String node, String target, int users, int warmupSeconds, int durationSeconds,
                        long startInMs, String image) {
}
