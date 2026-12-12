package bdsm.common.infrastructure.adapters.datalake;

import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.ports.Datalake;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeHierarchyDatalakeTest extends DatalakeContractTest {

    @TempDir
    Path root;

    @Override
    protected Datalake open() throws Exception {
        return new TimeHierarchyDatalake(root);
    }

    @Test
    void storesHeaderAndBodyInADateAndHourFolder() throws Exception {
        String location = new TimeHierarchyDatalake(root).store(new Book(5, "Title: X", "body"));

        Path directory = root.resolve(location);
        assertTrue(location.matches("\\d{8}/\\d{2}"), location);
        assertTrue(Files.exists(directory.resolve("5.header.txt")));
        assertTrue(Files.exists(directory.resolve("5.body.txt")));
    }

    @Test
    void aMissingRootFolderIsCreatedAgain() throws Exception {
        Path folder = root.resolve("lake");
        Datalake datalake = new TimeHierarchyDatalake(folder);
        Files.deleteIfExists(folder);

        datalake.checkAvailable();

        assertTrue(Files.isDirectory(folder));
    }

    @Test
    void aRootThatCannotBeAFolderIsNotReady() throws Exception {
        Path folder = root.resolve("lake");
        Datalake datalake = new TimeHierarchyDatalake(folder);
        Files.deleteIfExists(folder);
        Files.writeString(folder, "not a folder");

        var readiness = new DatalakeReadinessCheck(datalake).check();

        assertFalse(readiness.ready());
        assertTrue(readiness.reason().startsWith("datalake not available: "), readiness.reason());
    }
}
