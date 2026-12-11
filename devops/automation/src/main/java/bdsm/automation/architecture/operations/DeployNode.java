package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.MemoryPlans;
import bdsm.automation.architecture.domain.NodeLayout;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.MemoryPlan;
import bdsm.automation.architecture.model.NodeOrder;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.Workspace;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DeployNode {

    private static final long MONGO_WAIT_MS = 90_000;

    private final Workspace workspace;
    private final Containers containers;

    public DeployNode(Workspace workspace, Containers containers) {
        this.workspace = workspace;
        this.containers = containers;
    }

    public CommandResult execute(NodeOrder order) throws InterruptedException {
        Map<String, String> environment = new LinkedHashMap<>(order.environment());
        containers.info().ifPresent(info -> fillMemory(environment, MemoryPlans.forDockerMemory(info.memoryBytes())));
        workspace.writeEnvironment(order.design(), environment);
        Path compose = workspace.composeFile(order.design(), order.role());
        StringBuilder output = new StringBuilder();
        boolean hasServices = order.role() != Role.WORKER || !order.profiles().isEmpty();
        if (hasServices && order.pull()) {
            CommandResult pulled = containers.pull(compose, order.profiles());
            output.append(pulled.output());
            if (!pulled.ok()) return new CommandResult(pulled.exitCode(), output.toString());
        }
        if (hasServices) {
            CommandResult started = containers.up(compose, order.profiles());
            output.append(started.output());
            if (!started.ok()) return new CommandResult(started.exitCode(), output.toString());
        }
        if (order.role() == Role.WORKER && !order.profiles().contains("search")) {
            List<String> running = containers.list("stage3-").stream()
                    .filter(container -> container.running() && NodeLayout.SERVICE_CONTAINERS.contains(container.name()))
                    .map(container -> container.name()).toList();
            if (!running.isEmpty()) output.append(containers.stop(running).output());
        }
        if (order.initReplicaSet()) {
            CommandResult initiated = initReplicaSet(compose);
            output.append(initiated.output());
            if (!initiated.ok()) return new CommandResult(initiated.exitCode(), output.toString());
        }
        return new CommandResult(0, output.toString());
    }

    private CommandResult initReplicaSet(Path compose) throws InterruptedException {
        long deadline = System.currentTimeMillis() + MONGO_WAIT_MS;
        while (!containers.health("stage3-mongo").map("healthy"::equals).orElse(false)) {
            if (System.currentTimeMillis() > deadline) return new CommandResult(1, "The MongoDB member of this PC is not healthy\n");
            Thread.sleep(2000);
        }
        return containers.runOnce(compose, List.of("init"), "replica-set-init");
    }

    private static void fillMemory(Map<String, String> environment, MemoryPlan plan) {
        environment.putIfAbsent("SERVICE_JAVA_OPTS", plan.serviceJavaOpts());
        environment.putIfAbsent("SEARCH_JAVA_OPTS", plan.searchJavaOpts());
        environment.putIfAbsent("MONGO_CACHE_GB", String.valueOf(plan.mongoCacheGb()));
    }
}
