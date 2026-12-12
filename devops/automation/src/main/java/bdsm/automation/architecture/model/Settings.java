package bdsm.automation.architecture.model;

public record Settings(int agentPort, String token, String imageTag, String booksTag, int gatewayPort,
                       String serviceJavaOpts, String searchJavaOpts, double mongoCacheGb,
                       int snapshotWaitMs, String searchCheckPath, boolean pull, String bookSource) {
}
