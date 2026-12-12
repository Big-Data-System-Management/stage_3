package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.ports.Agents;

import java.util.function.Consumer;

public class StopCluster {

    private final Agents agents;
    private final Consumer<String> progress;

    public StopCluster(Agents agents, Consumer<String> progress) {
        this.agents = agents;
        this.progress = progress;
    }

    public boolean execute(ClusterPlan plan, boolean removeData) {
        boolean ok = true;
        for (Node worker : plan.workers()) ok &= stop(plan, worker, Role.WORKER, removeData);
        ok &= stop(plan, plan.gateway(), Role.GATEWAY, removeData);
        return ok;
    }

    private boolean stop(ClusterPlan plan, Node node, Role role, boolean removeData) {
        progress.accept("Stopping " + node.name() + " (" + role.name().toLowerCase() + ")");
        try {
            CommandResult result = agents.stop(node, plan.design(), role, removeData);
            if (!result.ok()) progress.accept("Failed on " + node.name() + ":\n" + result.output());
            return result.ok();
        } catch (RuntimeException e) {
            progress.accept("Failed on " + node.name() + ": " + e.getMessage());
            return false;
        }
    }
}
