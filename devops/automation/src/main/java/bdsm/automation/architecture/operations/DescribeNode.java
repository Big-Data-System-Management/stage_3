package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.MemoryPlans;
import bdsm.automation.architecture.model.DockerInfo;
import bdsm.automation.architecture.model.NodeInfo;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.OperatingSystem;

public class DescribeNode {

    private final OperatingSystem system;
    private final Containers containers;
    private final String labPrefix;

    public DescribeNode(OperatingSystem system, Containers containers, String labPrefix) {
        this.system = system;
        this.containers = containers;
        this.labPrefix = labPrefix;
    }

    public NodeInfo execute() {
        DockerInfo docker = containers.info().orElse(null);
        return new NodeInfo(system.hostName(), system.name(), system.address(labPrefix).orElse(""), docker,
                docker == null ? null : MemoryPlans.forDockerMemory(docker.memoryBytes()), System.currentTimeMillis());
    }
}
