package bdsm.common.infrastructure.adapters.datalake;

import bdsm.common.architecture.model.Book;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeHierarchyDatalakeIndexTest {

    @TempDir
    Path root;

    private String writeBook(String day, String hour, int id, boolean header, boolean body) throws Exception {
        Path directory = Files.createDirectories(root.resolve(day).resolve(hour));
        if (header) Files.writeString(directory.resolve(id + ".header.txt"), "Title: X");
        if (body) Files.writeString(directory.resolve(id + ".body.txt"), "text");
        return day + "/" + hour;
    }

    private static List<Integer> ids(TimeHierarchyDatalake datalake) throws Exception {
        return List.copyOf(datalake.locations().keySet());
    }

    @Test
    void locatesABookStoredByAnotherInstanceAfterThisOneWasCreated() throws Exception {
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);
        assertTrue(datalake.locate(3).isEmpty());

        String location = new TimeHierarchyDatalake(root).store(new Book(3, "Title: X", "text"));

        assertEquals(location, datalake.locate(3).orElseThrow());
        assertEquals(List.of(3), ids(datalake));
    }

    @Test
    void ignoresAnIncompleteBookUntilItsBodyArrives() throws Exception {
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);
        String location = writeBook("20261028", "10", 4, true, false);

        assertTrue(datalake.locate(4).isEmpty());
        assertTrue(datalake.locations().isEmpty());

        Files.writeString(root.resolve(location).resolve("4.body.txt"), "text");

        assertEquals(location, datalake.locate(4).orElseThrow());
    }

    @Test
    void forgetsABookWhoseFilesWereDeleted() throws Exception {
        Path directory = root.resolve(new TimeHierarchyDatalake(root).store(new Book(5, "Title: X", "text")));
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);
        assertTrue(datalake.locate(5).isPresent());

        Files.delete(directory.resolve("5.body.txt"));

        assertTrue(datalake.locate(5).isEmpty());
        assertTrue(datalake.locations().isEmpty());
    }

    @Test
    void aRestartFindsBooksStoredInOldFoldersWhileTheServiceWasStopped() throws Exception {
        writeBook("20260101", "05", 1, true, true);
        writeBook("20260301", "09", 10, true, true);
        writeBook("20260301", "10", 11, true, true);
        new TimeHierarchyDatalake(root);
        writeBook("20260101", "05", 2, true, true);

        TimeHierarchyDatalake restarted = new TimeHierarchyDatalake(root);

        assertTrue(restarted.locate(2).isPresent());
        assertEquals(List.of(1, 2, 10, 11), ids(restarted));
    }

    @Test
    void ignoresAnOldIndexFileLeftInTheDatalakeRoot() throws Exception {
        writeBook("20261028", "10", 8, true, true);
        Files.writeString(root.resolve(".ingestion-index.tsv"), "ingestion-index-v1\nB\tnot-a-number\n");

        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);

        assertEquals(List.of(8), ids(datalake));
        assertTrue(datalake.locate(8).isPresent());
    }
}
