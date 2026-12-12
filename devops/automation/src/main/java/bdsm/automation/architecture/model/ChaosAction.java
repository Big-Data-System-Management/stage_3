package bdsm.automation.architecture.model;

import java.util.Locale;

public enum ChaosAction {
    KILL, STOP, PAUSE;

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static ChaosAction parse(String value) {
        return valueOf(value.strip().toUpperCase(Locale.ROOT));
    }
}
