package bdsm.automation.architecture.model;

public record MemoryPlan(double mongoCacheGb, int serviceHeapMb, int searchHeapMb) {

    public String serviceJavaOpts() {
        return "-Xmx" + serviceHeapMb + "m";
    }

    public String searchJavaOpts() {
        return "-Xmx" + searchHeapMb + "m";
    }
}
