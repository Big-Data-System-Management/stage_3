package bdsm.common.infrastructure.config;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;

public final class Config {

    private static final String HOSTNAME = hostname();

    private Config() {}

    public static String get(String name, String defaultValue) {
        String value = System.getProperty(name, System.getenv(name));
        return value == null || value.isBlank() ? defaultValue : value.strip();
    }

    public static int getInt(String name, int defaultValue) {
        String value = get(name, null);
        if (value == null) return defaultValue;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Setting " + name + " must be an integer, got: " + value);
        }
    }

    public static Path getPath(String name, String defaultValue) {
        return Path.of(get(name, defaultValue));
    }

    public static String nodeId() {
        return get("NODE_ID", HOSTNAME);
    }

    public static String role(String serviceName) {
        String suffix = "-service";
        String fallback = serviceName.endsWith(suffix) ? serviceName.substring(0, serviceName.length() - suffix.length()) : serviceName;
        return get("ROLE", fallback);
    }

    public static String instanceId() {
        return get("INSTANCE_ID", HOSTNAME);
    }

    private static String hostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "unknown";
        }
    }
}