package bdsm.automation.architecture.model;

import java.util.List;

public record IntegrityRow(String instance, int present, List<Integer> missing, int errors, List<Long> totals) {

    public IntegrityRow {
        missing = List.copyOf(missing);
        totals = List.copyOf(totals);
    }
}
