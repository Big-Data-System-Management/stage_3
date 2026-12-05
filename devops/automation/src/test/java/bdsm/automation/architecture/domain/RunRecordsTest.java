package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.ChaosAction;
import bdsm.automation.architecture.model.ChaosStep;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.IntegrityRow;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.RunSettings;
import bdsm.automation.architecture.model.Settings;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RunRecordsTest {

    private static final Settings SETTINGS = new Settings(7900, "secret", "latest", "latest", 80, "auto", "auto", 0, 60000, "/ready", true, "/app/books");
    private static final ClusterPlan PLAN = new ClusterPlan(Design.CENTRAL, new Node("PC1", "10.22.146.10"),
            List.of(new Node("PC2", "10.22.146.11"), new Node("PC3", "10.22.146.12"), new Node("PC4", "10.22.146.13")),
            List.of("PC2", "PC3", "PC4"), List.of(new Node("PC6", "10.22.146.15")), SETTINGS);

    @Test
    void theConfigurationListsTheActiveWorkersAndTheChaos() {
        RunSettings run = new RunSettings("central-chaos1", 2, 8, 10, 60,
                List.of(new ChaosStep("PC3", List.of("stage3-search"), ChaosAction.KILL, 30, 20)), "say \"hi\"");

        String csv = RunRecords.config(PLAN, run, PLAN.clients(), Instant.parse("2026-12-09T10:00:00Z"));

        assertEquals(RunRecords.CONFIG_HEADER + "\ncentral-chaos1,central,10.22.146.10,2,PC2 PC3,PC2 PC3 PC4,1,PC6,8,60,"
                + "\"say 'hi'\",2026-12-09T10:00:00Z,\"PC3:stage3-search:kill:30@20\"\n", csv);
    }

    @Test
    void theIntegrityReportKeepsASampleOfTheMissingBooks() {
        String csv = RunRecords.integrity("r1", List.of(new IntegrityRow("PC2", 3, List.of(7, 9), 0, List.of(4L, -1L))));

        assertEquals(RunRecords.INTEGRITY_HEADER + "\nr1,PC2,3,2,0,4 -1,7 9\n", csv);
    }
}
