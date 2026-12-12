package bdsm.automation.architecture.model;

public record Node(String name, String address) {

    public static Node parse(String value) {
        String[] parts = value.strip().split("@", 2);
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException("Expected NAME@ADDRESS, got: " + value);
        }
        return new Node(parts[0].strip(), parts[1].strip());
    }
}
