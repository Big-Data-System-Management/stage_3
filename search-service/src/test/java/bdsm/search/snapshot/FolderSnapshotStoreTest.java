package bdsm.search.snapshot;

import bdsm.common.events.BookProcessed;
import bdsm.common.model.BookMetadata;
import bdsm.search.repository.InMemoryIndex;
import bdsm.search.repository.IndexSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FolderSnapshotStoreTest {

    private static final BookMetadata ALICE = new BookMetadata(11, "Alice", "Lewis Carroll", "en", 1865);

    @TempDir
    Path root;

    @Test
    void anEmptyStoreHasNoLatestSnapshot() throws Exception {
        assertEquals(Optional.empty(), new FolderSnapshotStore(root.resolve("snapshots")).latest());
    }

    @Test
    void theLatestSnapshotIsTheMostRecentOneOfAnyInstance() throws Exception {
        FolderSnapshotStore store = new FolderSnapshotStore(root);
        store.save(snapshot("pc1-search-1", 2_000));
        store.save(snapshot("pc2-search-1", 3_000));
        store.save(snapshot("pc3-search-1", 1_000));

        IndexSnapshot latest = store.latest().orElseThrow();

        assertEquals("pc2-search-1", latest.instance());
        assertEquals(3_000, latest.takenAt());
        assertEquals(List.of(ALICE), latest.books());
    }

    @Test
    void savingKeepsOnlyTheNewestSnapshotOfEachInstance() throws Exception {
        FolderSnapshotStore store = new FolderSnapshotStore(root);
        store.save(snapshot("pc1-search-1", 1_000));
        store.save(snapshot("pc2-search-1", 1_500));
        store.save(snapshot("pc1-search-1", 2_000));

        try (Stream<Path> files = Files.list(root)) {
            assertEquals(List.of("index-0000000001500-pc2-search-1.json", "index-0000000002000-pc1-search-1.json"),
                    files.map(file -> file.getFileName().toString()).sorted().toList());
        }
    }

    private static IndexSnapshot snapshot(String instance, long takenAt) {
        InMemoryIndex index = new InMemoryIndex();
        index.apply(new BookProcessed(ALICE.bookId(), "test-node", ALICE, List.of("alice")));
        return index.snapshot(instance, takenAt);
    }
}
