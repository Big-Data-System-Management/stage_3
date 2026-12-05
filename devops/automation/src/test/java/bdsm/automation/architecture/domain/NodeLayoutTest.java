package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.model.Settings;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NodeLayoutTest {

    private static final Node GATEWAY = new Node("PC1", "10.22.146.10");
    private static final List<Node> WORKERS = List.of(new Node("PC2", "10.22.146.11"), new Node("PC3", "10.22.146.12"),
            new Node("PC4", "10.22.146.13"), new Node("PC5", "10.22.146.14"));
    private static final Settings SETTINGS = new Settings(7900, "secret", "latest", "latest", 80, "auto", "auto", 0, 60000, "/status", true, "/app/books");
    private static final ClusterPlan CENTRAL = new ClusterPlan(Design.CENTRAL, GATEWAY, WORKERS, List.of("PC2", "PC3", "PC4"),
            List.of(new Node("PC6", "10.22.146.15")), SETTINGS);

    @Test
    void aMongoWorkerOutsideTheActiveOnesKeepsOnlyItsMember() {
        assertEquals(List.of("mongo"), NodeLayout.profiles(CENTRAL, WORKERS.get(2), 2));
        assertEquals(List.of(), NodeLayout.profiles(CENTRAL, WORKERS.get(3), 2));
        assertEquals(List.of("mongo", "books", "ingestion", "indexing", "search"), NodeLayout.profiles(CENTRAL, WORKERS.get(0), 2));
    }

    @Test
    void theReplicatedDesignHasNoMongo() {
        ClusterPlan replicated = CENTRAL.withDesign(Design.REPLICATED);
        assertEquals(List.of("books", "ingestion", "indexing", "search"), NodeLayout.profiles(replicated, WORKERS.get(0), 4));
        assertFalse(NodeLayout.environment(replicated, WORKERS.get(0)).containsKey("MONGO_MEMBERS"));
        assertEquals(List.of(), replicated.mongoNodes());
    }

    @Test
    void theEnvironmentPointsToTheGatewayAndTheMembers() {
        var environment = NodeLayout.environment(CENTRAL, WORKERS.get(1));
        assertEquals("PC3", environment.get("NODE_ID"));
        assertEquals("10.22.146.12", environment.get("NODE_IP"));
        assertEquals("10.22.146.10", environment.get("GATEWAY_IP"));
        assertEquals("10.22.146.11:27017,10.22.146.12:27017,10.22.146.13:27017", environment.get("MONGO_MEMBERS"));
        assertFalse(environment.containsKey("SERVICE_JAVA_OPTS"));
    }

    @Test
    void rolesComeFromThePlan() {
        assertEquals(Role.GATEWAY, NodeLayout.role(CENTRAL, GATEWAY));
        assertEquals(Role.WORKER, NodeLayout.role(CENTRAL, WORKERS.get(3)));
        assertEquals(Role.CLIENT, NodeLayout.role(CENTRAL, new Node("PC6", "10.22.146.15")));
        assertThrows(IllegalArgumentException.class, () -> NodeLayout.activeWorkers(CENTRAL, 5));
    }
}
