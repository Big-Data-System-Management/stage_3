package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CatalogEntry;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.ContainerState;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.ports.Agents;
import bdsm.automation.architecture.ports.Results;
import bdsm.automation.architecture.ports.ServiceCatalog;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

public class CollectLogs {

    private final Agents agents;
    private final ServiceCatalog catalog;
    private final Results results;
    private final Consumer<String> progress;

    public CollectLogs(Agents agents, ServiceCatalog catalog, Results results, Consumer<String> progress) {
        this.agents = agents;
        this.catalog = catalog;
        this.results = results;
        this.progress = progress;
    }

    public boolean execute(ClusterPlan plan, String label) {
        String folder = "logs-" + label;
        boolean ok = true;
        int saved = 0;
        Set<String> visited = new HashSet<>();
        for (Node node : plan.nodes()) {
            if (!visited.add(node.address())) continue;
            try {
                List<String> names = agents.containers(node).stream().map(ContainerState::name).toList();
                for (String name : names) {
                    results.write(folder, node.name() + "-" + name + ".log", agents.allLogs(node, name));
                    saved++;
                }
                progress.accept(node.name() + ": " + (names.isEmpty() ? "no stage3 containers" : String.join(", ", names)));
            } catch (RuntimeException e) {
                ok = false;
                progress.accept(node.name() + ": " + e.getMessage());
            }
        }
        StringBuilder registered = new StringBuilder("service,id,node,address,port,passing\n");
        try {
            for (String service : List.of("ingestion", "indexing", "search")) {
                for (CatalogEntry entry : catalog.entries(plan.gateway().address() + ":8500", service)) {
                    registered.append(String.join(",", entry.service(), entry.id(), entry.node(), entry.address(),
                            String.valueOf(entry.port()), String.valueOf(entry.passing()))).append('\n');
                }
            }
            results.write(folder, "consul-catalog.csv", registered.toString());
        } catch (RuntimeException e) {
            progress.accept("Consul: " + e.getMessage());
        }
        progress.accept("Saved " + saved + " container logs in " + results.folder(folder));
        return ok;
    }
}
