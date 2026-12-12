package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.RunRecords;
import bdsm.automation.architecture.model.ChaosAction;
import bdsm.automation.architecture.model.ChaosOrder;
import bdsm.automation.architecture.model.ChaosOutcome;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.HealthProbe;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public class RunChaosOnNode {

    private static final Duration CHECK_TIMEOUT = Duration.ofSeconds(2);
    private static final long CHECK_PAUSE_MS = 250;

    private final Containers containers;
    private final HealthProbe probe;

    public RunChaosOnNode(Containers containers, HealthProbe probe) {
        this.containers = containers;
        this.probe = probe;
    }

    public ChaosOutcome execute(ChaosOrder order) throws InterruptedException {
        StringBuilder events = new StringBuilder(RunRecords.CHAOS_HEADER).append('\n');
        StringBuilder output = new StringBuilder();
        Thread.sleep(Math.max(0, order.startInMs()));
        event(events, order, "down");
        CommandResult down = switch (order.action()) {
            case KILL -> containers.kill(order.containers());
            case STOP -> containers.stop(order.containers());
            case PAUSE -> containers.pause(order.containers());
        };
        output.append(down.output());
        if (!down.ok()) return new ChaosOutcome(false, output.toString(), events.toString());
        Thread.sleep(order.downSeconds() * 1000L);
        event(events, order, "up");
        CommandResult up = order.action() == ChaosAction.PAUSE
                ? containers.unpause(order.containers()) : containers.start(order.containers());
        output.append(up.output());
        if (!up.ok()) return new ChaosOutcome(false, output.toString(), events.toString());
        if (!order.checkUrls().isEmpty()) {
            boolean healthy = waitHealthy(order.checkUrls(), order.checkTimeoutSeconds());
            event(events, order, healthy ? "healthy" : "not_healthy");
            if (!healthy) output.append("Still not healthy after ").append(order.checkTimeoutSeconds()).append(" s\n");
        }
        return new ChaosOutcome(true, output.toString(), events.toString());
    }

    private boolean waitHealthy(List<String> urls, int timeoutSeconds) throws InterruptedException {
        List<String> pending = new ArrayList<>(urls);
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (!pending.isEmpty() && System.currentTimeMillis() < deadline) {
            pending.removeIf(url -> probe.status(url, CHECK_TIMEOUT) == 200);
            if (!pending.isEmpty()) Thread.sleep(CHECK_PAUSE_MS);
        }
        return pending.isEmpty();
    }

    private static void event(StringBuilder events, ChaosOrder order, String name) {
        long now = System.currentTimeMillis();
        for (String container : order.containers()) {
            events.append(String.join(",", order.runId(), order.node(), container, order.action().label(), name, String.valueOf(now))).append('\n');
        }
    }
}
