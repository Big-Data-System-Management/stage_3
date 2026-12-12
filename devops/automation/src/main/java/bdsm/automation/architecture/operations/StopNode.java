package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.NodeLayout;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.Workspace;

import java.util.Map;

public class StopNode {

    private static final Map<String, String> PLACEHOLDER = Map.of(
            "NODE_ID", "stopped", "NODE_IP", "127.0.0.1", "GATEWAY_IP", "127.0.0.1", "MONGO_MEMBERS", "127.0.0.1:27017");

    private final Workspace workspace;
    private final Containers containers;

    public StopNode(Workspace workspace, Containers containers) {
        this.workspace = workspace;
        this.containers = containers;
    }

    public CommandResult execute(Design design, Role role, boolean removeData) {
        if (!workspace.hasEnvironment(design)) workspace.writeEnvironment(design, PLACEHOLDER);
        return containers.down(workspace.composeFile(design, role), NodeLayout.ALL_PROFILES, removeData);
    }
}
