package bdsm.search.snapshot;

import bdsm.common.events.BookProcessed;
import bdsm.common.model.BookMetadata;
import bdsm.search.replica.SnapshotStore;
import bdsm.search.repository.InMemoryIndex;
import bdsm.search.repository.IndexSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

abstract class SnapshotStoreContractTest {

    static final BookMetadata ALICE = new BookMetadata(11, "Alice", "Lewis Carroll", "en", 1865);
    static final BookMetadata MOBY = new BookMetadata(2701, "Moby Dick", "Herman Melville", "en", 1851);

    protected abstract SnapshotStore open() throws Exception;

    protected abstract List<String> storedNames() throws Exception;

    @Test
    void anEmptyStoreHasNoLatestSnapshot() throws Exception {
        assertEquals(Optional.empty(), open().latest());
    }

    @Test
    void theLatestSnapshotIsTheMostRecentOneOfAnyInstance() throws Exception {
        SnapshotStore store = open();
        store.save(snapshot("pc1-search-1", 2_000, ALICE));
        store.save(snapshot("pc2-search-1", 3_000, MOBY));
        store.save(snapshot("pc3-search-1", 1_000, ALICE));

        IndexSnapshot latest = open().latest().orElseThrow();

        assertEquals("pc2-search-1", latest.instance());
        assertEquals(3_000, latest.takenAt());
        assertEquals(List.of(MOBY), latest.books());
    }

    @Test
    void savingDeletesOnlyTheOlderSnapshotsOfTheSameInstance() throws Exception {
        SnapshotStore store = open();
        store.save(snapshot("pc1-search-1", 1_000, ALICE));
        store.save(snapshot("pc2-search-1", 1_500, ALICE));
        store.save(snapshot("pc1-search-1", 2_000, ALICE));

        assertEquals(List.of("index-0000000001500-pc2-search-1.json.gz", "index-0000000002000-pc1-search-1.json.gz"), storedNames());
    }

    @Test
    void aSavedSnapshotIsReadBackUnchanged() throws Exception {
        InMemoryIndex index = new InMemoryIndex();
        index.apply(new BookProcessed(ALICE.bookId(), "pc2", ALICE, List.of("alice", "rabbit")));
        index.apply(new BookProcessed(MOBY.bookId(), "pc2", MOBY, List.of("whale", "rabbit")));
        IndexSnapshot saved = index.snapshot("pc1-search-1", 4_000);

        open().save(saved);
        IndexSnapshot read = open().latest().orElseThrow();

        assertEquals(saved.instance(), read.instance());
        assertEquals(saved.takenAt(), read.takenAt());
        assertEquals(saved.lastBook(), read.lastBook());
        assertEquals(saved.books(), read.books());
        assertEquals(saved.postings().keySet(), read.postings().keySet());
        saved.postings().forEach((term, ids) -> assertArrayEquals(ids, read.postings().get(term), term));
    }

    static IndexSnapshot snapshot(String instance, long takenAt, BookMetadata book) {
        InMemoryIndex index = new InMemoryIndex();
        index.apply(new BookProcessed(book.bookId(), "test-node", book, List.of("word")));
        return index.snapshot(instance, takenAt);
    }
}
