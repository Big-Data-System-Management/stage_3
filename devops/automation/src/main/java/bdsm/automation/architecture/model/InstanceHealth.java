package bdsm.automation.architecture.model;

public record InstanceHealth(String node, String service, String url, int status, int ready) {

    public boolean alive() {
        return status == 200;
    }

    public boolean isReady() {
        return ready == 200;
    }
}
