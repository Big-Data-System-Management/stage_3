package bdsm.automation.architecture.model;

public record NodeInfo(String name, String operatingSystem, String address, DockerInfo docker, MemoryPlan memoryPlan,
                       long clockMs) {
}
