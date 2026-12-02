package bdsm.common.log;

import java.util.Locale;

public enum TaskResult {
    OK, SKIPPED, MISSING, INVALID, ERROR;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
