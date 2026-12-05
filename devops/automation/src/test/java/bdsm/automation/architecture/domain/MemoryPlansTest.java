package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.MemoryPlan;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MemoryPlansTest {

    private static final long GB = 1024L * 1024 * 1024;

    @Test
    void matchesThePlanOfTheLabScripts() {
        assertEquals(new MemoryPlan(0.5, 256, 512), MemoryPlans.forDockerMemory(4 * GB));
        assertEquals(new MemoryPlan(0.75, 512, 1024), MemoryPlans.forDockerMemory(6 * GB));
        assertEquals(new MemoryPlan(1.0, 768, 1536), MemoryPlans.forDockerMemory(8 * GB));
    }
}
