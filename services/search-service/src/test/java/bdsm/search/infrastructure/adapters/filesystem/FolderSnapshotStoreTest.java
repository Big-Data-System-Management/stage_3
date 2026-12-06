package bdsm.search.infrastructure.adapters.filesystem;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.search.architecture.model.IndexSnapshot;
import bdsm.search.infrastructure.adapters.memory.InMemoryIndex;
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
            assertEquals(List.of("index-0000000001500-pc2-search-1.json.gz", "index-0000000002000-pc1-search-1.json.gz"),
                    files.map(file -> file.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void snapshotsAreStoredCompressedWithGzip() throws Exception {
        FolderSnapshotStore store = new FolderSnapshotStore(root);
        store.save(snapshot("pc1-search-1", 1_000));

        byte[] content = Files.readAllBytes(root.resolve("index-0000000001000-pc1-search-1.json.gz"));

        assertEquals(0x1f, content[0] & 0xff);
        assertEquals(0x8b, content[1] & 0xff);
    }

    private static IndexSnapshot snapshot(String instance, long takenAt) {
        InMemoryIndex index = new InMemoryIndex();
        index.apply(new BookProcessed(ALICE.bookId(), "test-node", ALICE, List.of("alice")));
        return index.snapshot(instance, takenAt);
    }
}
