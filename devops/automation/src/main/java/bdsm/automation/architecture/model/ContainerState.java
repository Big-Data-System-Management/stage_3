package bdsm.automation.architecture.model;

public record ContainerState(String name, String image, String state, String status) {

    public boolean running() {
        return "running".equalsIgnoreCase(state);
    }
}
