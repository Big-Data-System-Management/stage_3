package bdsm.common.infrastructure.adapters.datalake;

import bdsm.common.architecture.model.Book;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeHierarchyDatalakeResilienceTest {

    @TempDir
    Path root;

    private String writeBook(String day, String hour, int id) throws IOException {
        Path directory = Files.createDirectories(root.resolve(day).resolve(hour));
        Files.writeString(directory.resolve(id + ".header.txt"), "Title: X");
        Files.writeString(directory.resolve(id + ".body.txt"), "text");
        return day + "/" + hour;
    }

    private static List<Integer> ids(TimeHierarchyDatalake datalake) throws IOException {
        return List.copyOf(datalake.locations().keySet());
    }

    @Test
    void ignoresTemporaryAndForeignFiles() throws Exception {
        Path directory = Files.createDirectories(root.resolve("20261028").resolve("10"));
        Files.writeString(directory.resolve("7.header.txt"), "Title: X");
        Files.writeString(directory.resolve("7.body.txt.tmp"), "half written");
        Files.writeString(directory.resolve("abc.body.txt"), "text");
        Files.writeString(directory.resolve("abc.header.txt"), "Title: X");
        Files.writeString(directory.resolve("notes.txt"), "text");
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);

        assertTrue(datalake.locations().isEmpty());
        assertTrue(datalake.locate(7).isEmpty());
    }

    @Test
    void listsManyBooksInAscendingOrder() throws Exception {
        List<Integer> ids = new ArrayList<>();
        for (int id = 1; id <= 300; id++) ids.add(id * 7);
        List<Integer> shuffled = new ArrayList<>(ids);
        Collections.shuffle(shuffled, new java.util.Random(42));
        int position = 0;
        for (int id : shuffled) writeBook("202610" + String.format("%02d", 1 + position / 30 % 28), String.format("%02d", position % 24), id);
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);

        assertEquals(ids, ids(datalake));
        for (int id : ids) assertTrue(datalake.locate(id).isPresent(), "book " + id);
    }

    @Test
    void supportsTheLargestBookId() throws Exception {
        String location = writeBook("20261028", "10", Integer.MAX_VALUE);
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);

        assertEquals(location, datalake.locate(Integer.MAX_VALUE).orElseThrow());
    }

    @Test
    void aBookPresentInTwoFoldersIsListedOnce() throws Exception {
        writeBook("20261028", "10", 5);
        writeBook("20261028", "11", 5);
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);

        assertEquals(List.of(5), ids(datalake));
        assertTrue(datalake.locate(5).isPresent());
    }

    @Test
    void findsABookThatWasDeletedAndStoredAgainInANewFolder() throws Exception {
        String first = writeBook("20261028", "10", 6);
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);
        assertEquals(first, datalake.locate(6).orElseThrow());

        Files.delete(root.resolve(first).resolve("6.header.txt"));
        Files.delete(root.resolve(first).resolve("6.body.txt"));
        String second = writeBook("20261028", "11", 6);

        assertEquals(second, datalake.locate(6).orElseThrow());
        assertEquals(List.of(6), ids(datalake));
    }

    @Test
    void locationsUseForwardSlashesAndTheTimeHierarchy() throws Exception {
        String stored = new TimeHierarchyDatalake(root).store(new Book(9, "h", "b"));
        TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);

        String location = datalake.locate(9).orElseThrow();

        assertTrue(location.matches("\\d{8}/\\d{2}"), location);
        assertEquals(stored, location);
    }

    @Test
    void readersKeepWorkingWhileBooksAreBeingStored() throws Exception {
        TimeHierarchyDatalake writer = new TimeHierarchyDatalake(root);
        TimeHierarchyDatalake observer = new TimeHierarchyDatalake(root);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> tasks = new ArrayList<>();
        tasks.add(pool.submit(() -> {
            start.await();
            for (int id = 1; id <= 60; id++) writer.store(new Book(id, "h", "b"));
            return null;
        }));
        for (int reader = 0; reader < 3; reader++) {
            tasks.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < 200; i++) {
                    observer.locate(1 + i % 60);
                    observer.locations();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> task : tasks) task.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        List<Integer> expected = new ArrayList<>();
        for (int id = 1; id <= 60; id++) expected.add(id);
        assertEquals(expected, ids(observer));
    }

    @Test
    void replicasStoringTheSameBookAtTheSameTimeDoNotCollide() throws Exception {
        String body = "b".repeat(200_000);
        int replicas = 4;
        ExecutorService pool = Executors.newFixedThreadPool(replicas);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> tasks = new ArrayList<>();
        for (int replica = 0; replica < replicas; replica++) {
            TimeHierarchyDatalake datalake = new TimeHierarchyDatalake(root);
            tasks.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < 50; i++) datalake.store(new Book(11, "h", body));
                return null;
            }));
        }
        start.countDown();
        for (Future<?> task : tasks) task.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        TimeHierarchyDatalake reader = new TimeHierarchyDatalake(root);
        assertEquals(body, reader.read(reader.locate(11).orElseThrow(), 11).body());
        try (Stream<Path> files = Files.walk(root)) {
            assertTrue(files.noneMatch(file -> file.getFileName().toString().endsWith(".tmp")));
        }
    }
}
