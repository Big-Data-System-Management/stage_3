package bdsm.automation.architecture.model;

import java.util.Locale;

public enum Design {
    CENTRAL, REPLICATED;

    public String folder() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Design parse(String value) {
        return valueOf(value.strip().toUpperCase(Locale.ROOT));
    }
}
