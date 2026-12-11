package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CatalogEntry;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.InstanceHealth;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.ports.HealthProbe;
import bdsm.automation.architecture.ports.ServiceCatalog;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ClusterStatus {

    public static final Map<String, Integer> SERVICES = Map.of("ingestion", 7001, "indexing", 7002, "search", 7003);
    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    private final HealthProbe probe;
    private final ServiceCatalog catalog;

    public ClusterStatus(HealthProbe probe, ServiceCatalog catalog) {
        this.probe = probe;
        this.catalog = catalog;
    }

    public List<InstanceHealth> instances(ClusterPlan plan) {
        List<InstanceHealth> result = new ArrayList<>();
        for (Node worker : plan.workers()) {
            for (String service : List.of("ingestion", "indexing", "search")) {
                String base = "http://" + worker.address() + ":" + SERVICES.get(service);
                result.add(new InstanceHealth(worker.name(), service, base, probe.status(base + "/status", TIMEOUT),
                        probe.status(base + "/ready", TIMEOUT)));
            }
        }
        return result;
    }

    public List<CatalogEntry> catalog(ClusterPlan plan) {
        List<CatalogEntry> result = new ArrayList<>();
        for (String service : List.of("ingestion", "indexing", "search")) {
            result.addAll(catalog.entries(plan.gateway().address() + ":8500", service));
        }
        return result;
    }
}
