package bdsm.automation.infrastructure.adapters.files;

import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.Design;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlanFileTest {

    private static Properties properties(String text) throws IOException {
        Properties values = new Properties();
        values.load(new StringReader(text));
        return values;
    }

    @Test
    void readsTheNodesAndTheirRoles() throws IOException {
        ClusterPlan plan = PlanFile.parse(properties("""
                design=central
                agent.token=abc
                gateway=PC1@10.22.146.10
                workers=PC2@10.22.146.11, PC3@10.22.146.12, PC4@10.22.146.13
                mongo=PC2,PC3,PC4
                clients=PC6@10.22.146.15
                gateway.port=8080
                """));
        assertEquals(Design.CENTRAL, plan.design());
        assertEquals(3, plan.workers().size());
        assertEquals("10.22.146.12", plan.node("pc3").orElseThrow().address());
        assertEquals(8080, plan.settings().gatewayPort());
        assertEquals(7900, plan.settings().agentPort());
    }

    @Test
    void rejectsAMongoMemberThatIsNotAWorker() {
        assertThrows(IllegalArgumentException.class, () -> PlanFile.parse(properties("""
                agent.token=abc
                gateway=PC1@10.22.146.10
                workers=PC2@10.22.146.11
                mongo=PC9
                """)));
    }
}
