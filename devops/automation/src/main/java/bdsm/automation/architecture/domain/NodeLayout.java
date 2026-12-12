package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.Role;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class NodeLayout {

    public static final List<String> SERVICE_PROFILES = List.of("books", "ingestion", "indexing", "search");
    public static final List<String> ALL_PROFILES = List.of("books", "mongo", "ingestion", "indexing", "search", "init", "tools");
    public static final List<String> SERVICE_CONTAINERS = List.of("stage3-ingestion", "stage3-indexing", "stage3-search");

    private NodeLayout() {
    }

    public static Role role(ClusterPlan plan, Node node) {
        if (plan.gateway().name().equals(node.name())) return Role.GATEWAY;
        if (plan.workers().contains(node)) return Role.WORKER;
        if (plan.clients().contains(node)) return Role.CLIENT;
        throw new IllegalArgumentException(node.name() + " is not in the plan");
    }

    public static List<Node> activeWorkers(ClusterPlan plan, int activeWorkers) {
        if (activeWorkers < 1 || activeWorkers > plan.workers().size()) {
            throw new IllegalArgumentException("Active workers must be between 1 and " + plan.workers().size() + ", got " + activeWorkers);
        }
        return plan.workers().subList(0, activeWorkers);
    }

    public static List<String> profiles(ClusterPlan plan, Node node, int activeWorkers) {
        if (role(plan, node) != Role.WORKER) return List.of();
        List<String> profiles = new ArrayList<>();
        boolean mongo = plan.design() == Design.CENTRAL && plan.mongoNames().contains(node.name());
        if (mongo) profiles.add("mongo");
        if (activeWorkers(plan, activeWorkers).contains(node)) profiles.addAll(SERVICE_PROFILES);
        return profiles;
    }

    public static Map<String, String> environment(ClusterPlan plan, Node node) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("NODE_ID", node.name());
        values.put("NODE_IP", node.address());
        values.put("GATEWAY_IP", plan.gateway().address());
        values.put("GATEWAY_PORT", String.valueOf(plan.settings().gatewayPort()));
        values.put("WORKER_TAG", plan.settings().imageTag());
        values.put("BROKER_TAG", plan.settings().imageTag());
        values.put("GATEWAY_TAG", plan.settings().imageTag());
        values.put("BOOKS_TAG", plan.settings().booksTag());
        values.put("BOOK_SOURCE", plan.settings().bookSource());
        values.put("SNAPSHOT_WAIT_MS", String.valueOf(plan.settings().snapshotWaitMs()));
        values.put("SEARCH_CHECK_PATH", plan.settings().searchCheckPath());
        putIfSet(values, "SERVICE_JAVA_OPTS", plan.settings().serviceJavaOpts());
        putIfSet(values, "SEARCH_JAVA_OPTS", plan.settings().searchJavaOpts());
        if (plan.settings().mongoCacheGb() > 0) values.put("MONGO_CACHE_GB", String.valueOf(plan.settings().mongoCacheGb()));
        if (plan.design() == Design.CENTRAL) values.put("MONGO_MEMBERS", plan.mongoMembers());
        return values;
    }

    private static void putIfSet(Map<String, String> values, String key, String value) {
        if (value != null && !value.isBlank() && !value.equalsIgnoreCase("auto")) values.put(key, value);
    }
}
