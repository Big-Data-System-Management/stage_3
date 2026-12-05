package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.Check;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.NodeInfo;
import bdsm.automation.architecture.ports.Agents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class CheckCluster {

    private static final long MAX_CLOCK_OFFSET_MS = 5000;

    private final Agents agents;

    public CheckCluster(Agents agents) {
        this.agents = agents;
    }

    public Map<Node, List<Check>> execute(ClusterPlan plan) {
        Map<Node, List<Check>> result = new LinkedHashMap<>();
        for (Node node : plan.nodes()) {
            List<Check> checks = new ArrayList<>();
            try {
                long sent = System.currentTimeMillis();
                NodeInfo info = agents.info(node);
                long received = System.currentTimeMillis();
                long offset = info.clockMs() - (sent + received) / 2;
                checks.add(new Check("Agent", true, info.name() + " on " + info.operatingSystem()));
                checks.add(new Check("Clock offset", Math.abs(offset) <= MAX_CLOCK_OFFSET_MS, offset + " ms from the coordinator"));
                checks.add(new Check("Address in plan", info.address().isEmpty() || info.address().equals(node.address()),
                        "plan " + node.address() + ", agent " + (info.address().isEmpty() ? "none found" : info.address())));
                List<String> peers = plan.workers().stream().filter(worker -> !worker.equals(node)).map(Node::address).toList();
                checks.addAll(agents.check(node, plan.gateway().equals(node) ? "" : plan.gateway().address(),
                        plan.settings().gatewayPort(), peers));
            } catch (RuntimeException e) {
                checks.add(new Check("Agent", false, "no answer from " + node.address() + ": " + e.getMessage()));
            }
            result.put(node, checks);
        }
        return result;
    }
}
