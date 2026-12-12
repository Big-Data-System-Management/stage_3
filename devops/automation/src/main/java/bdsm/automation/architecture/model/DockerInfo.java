package bdsm.automation.architecture.model;

public record DockerInfo(String serverVersion, String kernel, int cpus, long memoryBytes, String composeVersion) {
}
