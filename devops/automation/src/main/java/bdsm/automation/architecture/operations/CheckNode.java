package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.MemoryPlans;
import bdsm.automation.architecture.model.Check;
import bdsm.automation.architecture.model.DockerInfo;
import bdsm.automation.architecture.model.MemoryPlan;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.OperatingSystem;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public class CheckNode {

    public static final List<Integer> GATEWAY_PORTS = List.of(61616, 8161, 8500, 7070);
    public static final List<Integer> PEER_PORTS = List.of(27017, 7001, 7002, 7003);
    private static final long MIN_MEMORY = 6L * 1024 * 1024 * 1024;
    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    private final OperatingSystem system;
    private final Containers containers;
    private final String labPrefix;

    public CheckNode(OperatingSystem system, Containers containers, String labPrefix) {
        this.system = system;
        this.containers = containers;
        this.labPrefix = labPrefix;
    }

    public List<Check> execute(String gatewayAddress, int gatewayPort, List<String> peers) {
        List<Check> checks = new ArrayList<>();
        checks.add(new Check("Operating system", true, system.name()));
        Optional<DockerInfo> docker = containers.info();
        checks.add(new Check("Docker engine", docker.isPresent(), docker.map(info -> "server " + info.serverVersion()).orElse("Docker is not running")));
        docker.ifPresent(info -> {
            MemoryPlan plan = MemoryPlans.forDockerMemory(info.memoryBytes());
            checks.add(new Check("Docker resources", info.memoryBytes() >= MIN_MEMORY, String.format(Locale.ROOT,
                    "kernel %s, %d CPUs, %.1f GB", info.kernel(), info.cpus(), info.memoryBytes() / 1073741824.0)));
            checks.add(new Check("Memory plan", true, String.format(Locale.ROOT, "MongoDB cache %.2f GB, services %s, search %s",
                    plan.mongoCacheGb(), plan.serviceJavaOpts(), plan.searchJavaOpts())));
            checks.add(new Check("Docker Compose", !info.composeVersion().isBlank(), "version " + info.composeVersion()));
        });
        Optional<String> address = system.address(labPrefix);
        checks.add(new Check("Lab address", address.isPresent(), address.orElse("no " + labPrefix + "x address")));
        if (gatewayAddress != null && !gatewayAddress.isBlank()) {
            List<Integer> ports = new ArrayList<>(List.of(gatewayPort));
            ports.addAll(GATEWAY_PORTS);
            for (int port : ports) {
                checks.add(new Check("Gateway port " + port, system.isPortOpen(gatewayAddress, port, TIMEOUT), gatewayAddress + ":" + port));
            }
        }
        for (String peer : peers) {
            for (int port : PEER_PORTS) {
                checks.add(new Check("Peer " + peer + " port " + port, system.isPortOpen(peer, port, TIMEOUT), peer + ":" + port));
            }
        }
        return checks;
    }
}
