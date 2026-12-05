package bdsm.automation.architecture.model;

public record CatalogEntry(String service, String id, String node, String address, int port, boolean passing) {
}
