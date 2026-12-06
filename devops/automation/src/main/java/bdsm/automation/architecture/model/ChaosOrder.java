package bdsm.automation.architecture.model;

import java.util.List;

public record ChaosOrder(String runId, String node, List<String> containers, ChaosAction action, int downSeconds,
                         long startInMs, List<String> checkUrls, int checkTimeoutSeconds) {
}
