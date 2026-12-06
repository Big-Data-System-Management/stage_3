package bdsm.common.infrastructure.log;

import bdsm.common.architecture.model.TaskResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskLogTest {

    private final List<String> lines = new ArrayList<>();

    @Test
    void writesOneLineWithTheExactFormat() {
        TaskLog log = new TaskLog("pc3", "pc3-ingestion-1", "ingestion", lines::add);

        log.record("download", 11, TaskResult.OK, System.nanoTime());

        assertEquals(1, lines.size());
        assertTrue(lines.get(0).matches("node=pc3 instance=pc3-ingestion-1 role=ingestion task=download book=11 result=ok ms=\\d+"),
                lines.get(0));
    }

    @Test
    void aTaskWithoutBookUsesADash() {
        new TaskLog("pc2", "pc2-indexing-1", "indexing", lines::add).record("resync", null, TaskResult.ERROR, System.nanoTime());

        assertTrue(lines.get(0).startsWith("node=pc2 instance=pc2-indexing-1 role=indexing task=resync book=- result=error ms="),
                lines.get(0));
    }

    @Test
    void measuresTheMillisecondsSinceTheStart() {
        long start = System.nanoTime() - 1_250_000_000L;

        new TaskLog("pc1", "pc1-indexing-1", "indexing", lines::add).record("index", 7, TaskResult.SKIPPED, start);

        long ms = Long.parseLong(lines.get(0).substring(lines.get(0).lastIndexOf("ms=") + 3));
        assertTrue(ms >= 1250 && ms < 5000, lines.get(0));
    }

    @Test
    void valuesWithSpacesStayInOneField() {
        new TaskLog("lab pc 1", " ", "search", lines::add).record("index", 1, TaskResult.INVALID, System.nanoTime());

        assertTrue(lines.get(0).startsWith("node=lab_pc_1 instance=- role=search task=index book=1 result=invalid ms="), lines.get(0));
    }

    @Test
    void resultsAreWrittenInLowerCase() {
        assertEquals(List.of("ok", "skipped", "missing", "invalid", "error"),
                List.of(TaskResult.values()).stream().map(TaskResult::toString).toList());
    }
}
