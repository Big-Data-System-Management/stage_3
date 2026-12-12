package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.MemoryPlan;

public final class MemoryPlans {

    private static final double GB = 1024.0 * 1024 * 1024;

    private MemoryPlans() {
    }

    public static MemoryPlan forDockerMemory(long bytes) {
        double gb = bytes / GB;
        double cache = Math.max(0.25, Math.round(Math.min(1.0, (gb - 1) * 0.15) * 4) / 4.0);
        double budget = Math.max(1, gb - 1.5 - cache);
        int search = (int) Math.max(256, Math.floor(budget * 0.4 / 1.3 * 4) * 256);
        int other = (int) Math.max(256, Math.floor(budget * 0.2 / 1.3 * 4) * 256);
        return new MemoryPlan(cache, other, search);
    }
}
