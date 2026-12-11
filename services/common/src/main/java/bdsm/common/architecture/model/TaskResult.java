package bdsm.common.architecture.model;

import java.util.Locale;

public enum TaskResult {
    OK, SKIPPED, MISSING, INVALID, ERROR;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
