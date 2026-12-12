package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.NodeLayout;
import bdsm.automation.architecture.model.CatalogEntry;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.NodeOrder;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.ports.Agents;
import bdsm.automation.architecture.ports.ServiceCatalog;

import java.util.List;
import java.util.function.Consumer;

public class DeployCluster {

    private static final long READY_WAIT_MS = 600_000;

    private final Agents agents;
    private final ServiceCatalog catalog;
    private final Consumer<String> progress;

    public DeployCluster(Agents agents, ServiceCatalog catalog, Consumer<String> progress) {
        this.agents = agents;
        this.catalog = catalog;
        this.progress = progress;
    }

    public boolean execute(ClusterPlan plan, int activeWorkers) throws InterruptedException {
        List<Node> active = NodeLayout.activeWorkers(plan, activeWorkers);
        if (!deploy(plan, plan.gateway(), activeWorkers, false)) return false;
        for (Node worker : plan.workers()) {
            if (!deploy(plan, worker, activeWorkers, false)) return false;
        }
        if (plan.design() == Design.CENTRAL && !deploy(plan, plan.mongoNodes().get(0), activeWorkers, true)) return false;
        return waitForSearch(plan, active.size());
    }

    private boolean deploy(ClusterPlan plan, Node node, int activeWorkers, boolean initReplicaSet) throws InterruptedException {
        Role role = NodeLayout.role(plan, node);
        List<String> profiles = NodeLayout.profiles(plan, node, activeWorkers);
        progress.accept(String.format("%s %s (%s) %s%s", initReplicaSet ? "Initiating the replica set on" : "Deploying",
                node.name(), role.name().toLowerCase(), profiles.isEmpty() ? "" : "profiles " + String.join(",", profiles),
                role == Role.WORKER && profiles.isEmpty() ? "nothing to run" : ""));
        NodeOrder order = new NodeOrder(plan.design(), role, NodeLayout.environment(plan, node), profiles,
                plan.settings().pull() && !initReplicaSet, initReplicaSet);
        CommandResult result = agents.deploy(node, order);
        if (!result.ok()) {
            progress.accept("Failed on " + node.name() + ":\n" + result.output());
            return false;
        }
        return true;
    }

    private boolean waitForSearch(ClusterPlan plan, int expected) throws InterruptedException {
        String consul = plan.gateway().address() + ":8500";
        long deadline = System.currentTimeMillis() + READY_WAIT_MS;
        long passing = 0;
        while (System.currentTimeMillis() < deadline) {
            try {
                passing = catalog.entries(consul, "search").stream().filter(CatalogEntry::passing).count();
            } catch (RuntimeException e) {
                passing = 0;
            }
            if (passing >= expected) {
                progress.accept(passing + " search instances are healthy in Consul");
                return true;
            }
            Thread.sleep(2000);
        }
        progress.accept("Only " + passing + " of " + expected + " search instances became healthy");
        return false;
    }
}
