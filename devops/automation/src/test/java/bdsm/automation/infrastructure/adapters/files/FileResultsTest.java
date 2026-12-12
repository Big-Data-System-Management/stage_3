package bdsm.automation.infrastructure.adapters.files;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileResultsTest {

    @TempDir
    Path base;

    @Test
    void writesReadsAndDeletesInsideTheRunFolder() {
        FileResults results = new FileResults(base);

        results.write("central-u8", "summary.csv", "a,b\n");

        assertEquals(Optional.of("a,b\n"), results.read("central-u8", "summary.csv"));
        results.delete("central-u8", "summary.csv");
        assertEquals(Optional.empty(), results.read("central-u8", "summary.csv"));
    }

    @Test
    void refusesNamesThatLeaveTheResultsFolder() {
        FileResults results = new FileResults(base);

        assertThrows(IllegalArgumentException.class, () -> results.write("..", "x.csv", ""));
        assertThrows(IllegalArgumentException.class, () -> results.write("run", "../x.csv", ""));
    }
}
