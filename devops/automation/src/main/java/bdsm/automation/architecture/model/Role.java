package bdsm.automation.architecture.model;

import java.util.Locale;

public enum Role {
    GATEWAY, WORKER, CLIENT;

    public String composeName() {
        return name().toLowerCase(Locale.ROOT) + "-node.yml";
    }

    public static Role parse(String value) {
        return valueOf(value.strip().toUpperCase(Locale.ROOT));
    }
}
