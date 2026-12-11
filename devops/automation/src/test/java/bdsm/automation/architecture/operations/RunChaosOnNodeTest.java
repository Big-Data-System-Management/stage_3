package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.ChaosAction;
import bdsm.automation.architecture.model.ChaosOrder;
import bdsm.automation.architecture.model.ChaosOutcome;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunChaosOnNodeTest {

    @Test
    void killsStartsAndWaitsUntilTheServicesAreHealthyAgain() throws Exception {
        RecordingContainers containers = new RecordingContainers();
        int[] probes = {0};
        RunChaosOnNode chaos = new RunChaosOnNode(containers, (url, timeout) -> ++probes[0] < 3 ? 503 : 200);

        ChaosOutcome outcome = chaos.execute(new ChaosOrder("r1", "PC3", List.of("stage3-search"), ChaosAction.KILL, 0, 0,
                List.of("http://localhost:7003/ready"), 10));

        assertTrue(outcome.ok());
        assertEquals(List.of("kill stage3-search", "start stage3-search"), containers.calls);
        List<String> events = outcome.events().lines().skip(1).map(line -> line.split(",")[4]).toList();
        assertEquals(List.of("down", "up", "healthy"), events);
    }

    @Test
    void aPausedContainerIsUnpaused() throws Exception {
        RecordingContainers containers = new RecordingContainers();

        ChaosOutcome outcome = new RunChaosOnNode(containers, (url, timeout) -> 200)
                .execute(new ChaosOrder("r1", "PC4", List.of("stage3-mongo"), ChaosAction.PAUSE, 0, 0, List.of(), 10));

        assertTrue(outcome.ok());
        assertEquals(List.of("pause stage3-mongo", "unpause stage3-mongo"), containers.calls);
        assertEquals(3, outcome.events().lines().count());
    }
}
