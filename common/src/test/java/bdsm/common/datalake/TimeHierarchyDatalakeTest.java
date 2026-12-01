package bdsm.common.datalake;

import bdsm.common.model.Book;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeHierarchyDatalakeTest {

    @TempDir
    Path root;

    @Test
    void storesHeaderAndBodyInADateAndHourFolder() throws Exception {
        String location = new TimeHierarchyDatalake(root).store(new Book(5, "Title: X", "body"));

        Path directory = root.resolve(location);
        assertTrue(location.matches("\\d{8}/\\d{2}"), location);
        assertTrue(Files.exists(directory.resolve("5.header.txt")));
        assertTrue(Files.exists(directory.resolve("5.body.txt")));
    }

    @Test
    void findsBooksStoredByAnotherInstance() throws Exception {
        String location = new TimeHierarchyDatalake(root).store(new Book(7, "Title: Y", "text"));

        TimeHierarchyDatalake reopened = new TimeHierarchyDatalake(root);

        assertEquals(Optional.of(location), reopened.locate(7));
        assertEquals(new Book(7, "Title: Y", "text"), reopened.read(location, 7));
        assertTrue(reopened.locate(8).isEmpty());
    }

    @Test
    void locationsIncludeBooksStoredAfterTheInstanceWasCreated() throws Exception {
        TimeHierarchyDatalake reader = new TimeHierarchyDatalake(root);
        new TimeHierarchyDatalake(root).store(new Book(9, "h", "b"));
        new TimeHierarchyDatalake(root).store(new Book(3, "h", "b"));

        assertEquals(List.of(3, 9), List.copyOf(reader.locations().keySet()));
    }
}