package bdsm.automation.architecture.model;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

public record ClusterPlan(Design design, Node gateway, List<Node> workers, List<String> mongoNames,
                          List<Node> clients, Settings settings) {

    public ClusterPlan {
        workers = List.copyOf(workers);
        mongoNames = List.copyOf(mongoNames);
        clients = List.copyOf(clients);
        for (String name : mongoNames) {
            if (workers.stream().noneMatch(worker -> worker.name().equals(name))) {
                throw new IllegalArgumentException("MongoDB member " + name + " is not one of the workers");
            }
        }
        if (design == Design.CENTRAL && mongoNames.isEmpty()) {
            throw new IllegalArgumentException("The central design needs at least one MongoDB member");
        }
    }

    public List<Node> nodes() {
        return Stream.of(List.of(gateway), workers, clients).flatMap(List::stream).toList();
    }

    public Optional<Node> node(String name) {
        return nodes().stream().filter(node -> node.name().equalsIgnoreCase(name)).findFirst();
    }

    public List<Node> mongoNodes() {
        if (design != Design.CENTRAL) return List.of();
        return workers.stream().filter(worker -> mongoNames.contains(worker.name())).toList();
    }

    public String mongoMembers() {
        return String.join(",", mongoNodes().stream().map(node -> node.address() + ":27017").toList());
    }

    public ClusterPlan withDesign(Design other) {
        return new ClusterPlan(other, gateway, workers, mongoNames, clients, settings);
    }
}
