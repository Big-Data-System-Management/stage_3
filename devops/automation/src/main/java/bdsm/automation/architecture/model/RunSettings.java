package bdsm.automation.architecture.model;

import java.util.List;

public record RunSettings(String runId, int activeWorkers, int usersPerClient, int warmupSeconds, int durationSeconds,
                          List<ChaosStep> chaos, String notes) {

    public RunSettings {
        chaos = List.copyOf(chaos);
    }
}
