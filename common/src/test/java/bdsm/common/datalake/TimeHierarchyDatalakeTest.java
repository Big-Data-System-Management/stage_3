package bdsm.common.datalake;

import bdsm.common.model.Book;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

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
}
