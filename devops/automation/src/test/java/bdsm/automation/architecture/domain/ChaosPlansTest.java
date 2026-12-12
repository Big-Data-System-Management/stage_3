package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.ChaosAction;
import bdsm.automation.architecture.model.ChaosStep;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChaosPlansTest {

    @Test
    void parsesSeveralStepsAndCompletesTheContainerNames() {
        List<ChaosStep> steps = ChaosPlans.parse("PC3:ingestion+indexing+stage3-search:kill:30@20; PC4:mongo:pause:15@25");

        assertEquals(List.of(
                new ChaosStep("PC3", List.of("stage3-ingestion", "stage3-indexing", "stage3-search"), ChaosAction.KILL, 30, 20),
                new ChaosStep("PC4", List.of("stage3-mongo"), ChaosAction.PAUSE, 15, 25)), steps);
    }

    @Test
    void noSpecMeansNoChaos() {
        assertEquals(List.of(), ChaosPlans.parse(null));
        assertEquals(List.of(), ChaosPlans.parse(" "));
    }

    @Test
    void rejectsMalformedSteps() {
        assertThrows(IllegalArgumentException.class, () -> ChaosPlans.parse("PC3:search:kill:30"));
        assertThrows(IllegalArgumentException.class, () -> ChaosPlans.parse("PC3:search:explode:30@20"));
        assertThrows(IllegalArgumentException.class, () -> ChaosPlans.parse("PC3:search:kill:-1@20"));
        assertThrows(IllegalArgumentException.class, () -> ChaosPlans.parse("PC3::kill:30@20"));
    }

    @Test
    void checksTheServicesOfTheNodeAndSkipsMongo() {
        assertEquals(List.of("http://localhost:7002/ready", "http://localhost:7003/status"),
                ChaosPlans.checkUrls(List.of("stage3-indexing", "stage3-search", "stage3-mongo"), "/status"));
    }
}
