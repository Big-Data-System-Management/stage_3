package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.ContainerState;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.NodeOrder;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.ports.Workspace;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeployNodeTest {

    @Test
    void aWorkerLeftWithoutProfilesOnlyStopsItsServices() throws Exception {
        RecordingContainers containers = new RecordingContainers();
        containers.containers.add(new ContainerState("stage3-search", "worker", "running", "Up"));
        containers.containers.add(new ContainerState("stage3-indexing", "worker", "running", "Up"));
        containers.containers.add(new ContainerState("stage3-mongo", "mongo", "running", "Up"));
        containers.containers.add(new ContainerState("stage3-stats", "docker", "running", "Up"));

        CommandResult result = new DeployNode(new FakeWorkspace(), containers)
                .execute(new NodeOrder(Design.REPLICATED, Role.WORKER, Map.of(), List.of(), true, false));

        assertTrue(result.ok());
        assertEquals(List.of("stop stage3-search stage3-indexing"), containers.calls);
    }

    @Test
    void aWorkerWithProfilesPullsAndStartsThem() throws Exception {
        RecordingContainers containers = new RecordingContainers();

        CommandResult result = new DeployNode(new FakeWorkspace(), containers)
                .execute(new NodeOrder(Design.CENTRAL, Role.WORKER, Map.of(), List.of("books", "search"), true, false));

        assertTrue(result.ok());
        assertEquals(List.of("pull books search", "up books search"), containers.calls);
    }

    @Test
    void theGatewayStartsWithoutProfiles() throws Exception {
        RecordingContainers containers = new RecordingContainers();

        CommandResult result = new DeployNode(new FakeWorkspace(), containers)
                .execute(new NodeOrder(Design.CENTRAL, Role.GATEWAY, Map.of(), List.of(), false, false));

        assertTrue(result.ok());
        assertEquals(List.of("up "), containers.calls);
    }

    private static class FakeWorkspace implements Workspace {

        @Override
        public Path repository() {
            return Path.of(".");
        }

        @Override
        public Path composeFile(Design design, Role role) {
            return Path.of(design.folder(), role.composeName());
        }

        @Override
        public boolean hasEnvironment(Design design) {
            return false;
        }

        @Override
        public void writeEnvironment(Design design, Map<String, String> values) {
        }
    }
}
