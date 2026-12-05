package bdsm.common.architecture.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record Readiness(boolean ready, String reason, Map<String, Object> data) {

    private static final String READY = "ready";

    public Readiness {
        if (reason == null || reason.isBlank()) throw new IllegalArgumentException("A readiness needs a reason");
        data = Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    public static Readiness ok() {
        return new Readiness(true, READY, Map.of());
    }

    public static Readiness notReady(String reason) {
        return new Readiness(false, reason, Map.of());
    }

    public static Readiness of(boolean ready, String reason) {
        return new Readiness(ready, reason, Map.of());
    }

    public Readiness with(String key, Object value) {
        if (value == null) return this;
        Map<String, Object> extended = new LinkedHashMap<>(data);
        extended.put(key, value);
        return new Readiness(ready, reason, extended);
    }
}
