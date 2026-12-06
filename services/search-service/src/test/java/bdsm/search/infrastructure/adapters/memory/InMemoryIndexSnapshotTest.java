package bdsm.search.infrastructure.adapters.memory;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.common.infrastructure.json.Json;
import bdsm.search.architecture.model.BookFilter;
import bdsm.search.architecture.model.IndexSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class InMemoryIndexSnapshotTest {

    private static final BookFilter NO_FILTER = new BookFilter(null, null, null);
    private static final BookMetadata ALICE = new BookMetadata(11, "Alice's Adventures in Wonderland", "Lewis Carroll", "en", 1865);
    private static final BookMetadata QUIJOTE = new BookMetadata(2000, "Don Quijote", "Miguel de Cervantes", "es", 1605);
    private static final BookMetadata NO_YEAR = new BookMetadata(30, "Anonymous Tales", null, null, null);
    private static final BookMetadata HAMLET = new BookMetadata(1524, "Hamlet", "William Shakespeare", "en", 1603);

    private InMemoryIndex source;

    @BeforeEach
    void seed() {
        source = new InMemoryIndex();
        source.apply(processed(ALICE, "alice", "adventures"));
        source.apply(processed(QUIJOTE, "quijote", "adventures"));
        source.apply(processed(NO_YEAR, "tales"));
    }

    @Test
    void restoringASnapshotGivesTheSameIndex() {
        InMemoryIndex copy = new InMemoryIndex();

        copy.restore(source.snapshot("pc1-search-1", 1000L));

        assertSameIndex(source, copy);
    }

    @Test
    void aSnapshotSurvivesAJsonRoundTrip() {
        String json = Json.GSON.toJson(source.snapshot("pc1-search-1", 1000L));
        InMemoryIndex copy = new InMemoryIndex();

        copy.restore(Json.GSON.fromJson(json, IndexSnapshot.class));

        assertSameIndex(source, copy);
    }

    @Test
    void aSnapshotRecordsWhoTookItWhenAndTheLastBook() {
        IndexSnapshot snapshot = source.snapshot("pc1-search-1", 1000L);

        assertEquals("pc1-search-1", snapshot.instance());
        assertEquals(1000L, snapshot.takenAt());
        assertEquals(3, snapshot.books().size());
        assertEquals(30, snapshot.lastBook());
    }

    @Test
    void restoringKeepsTheBooksAppliedBefore() {
        InMemoryIndex copy = new InMemoryIndex();
        copy.apply(processed(HAMLET, "hamlet", "adventures"));

        copy.restore(source.snapshot("pc1-search-1", 1000L));

        assertEquals(4, copy.size());
        assertEquals(Map.of("adventures", Set.of(11, 1524, 2000)), copy.findPostings(Set.of("adventures")));
        assertEquals(1524, copy.lastBook());
    }

    @Test
    void aSnapshotDoesNotChangeWhenNewBooksArrive() {
        IndexSnapshot snapshot = source.snapshot("pc1-search-1", 1000L);

        source.apply(processed(HAMLET, "adventures"));

        assertArrayEquals(new int[]{11, 2000}, snapshot.postings().get("adventures"));
        assertEquals(3, snapshot.books().size());
    }

    @Test
    void postingsAreSortedWithoutDuplicatesWhateverTheOrderOfArrival() {
        InMemoryIndex index = new InMemoryIndex();
        index.apply(processed(QUIJOTE, "adventures", "adventures"));
        index.apply(processed(ALICE, "adventures"));
        index.apply(processed(HAMLET, "adventures"));
        index.apply(processed(ALICE, "adventures"));

        assertArrayEquals(new int[]{11, 1524, 2000}, index.snapshot("pc1-search-1", 1000L).postings().get("adventures"));
    }

    @Test
    void restoringMergesThePostingsOfTheSnapshotWithTheBooksAlreadyApplied() {
        InMemoryIndex copy = new InMemoryIndex();
        copy.apply(processed(HAMLET, "adventures"));

        copy.restore(source.snapshot("pc1-search-1", 1000L));

        assertArrayEquals(new int[]{11, 1524, 2000}, copy.snapshot("pc1-search-1", 2000L).postings().get("adventures"));
    }

    private static void assertSameIndex(InMemoryIndex expected, InMemoryIndex actual) {
        Set<String> terms = Set.of("alice", "adventures", "quijote", "tales", "missing");
        assertEquals(expected.findPostings(terms), actual.findPostings(terms));
        Set<Integer> ids = Set.of(11, 2000, 30, 999);
        assertEquals(expected.findPublished(ids, NO_FILTER, 0, 20), actual.findPublished(ids, NO_FILTER, 0, 20));
        assertEquals(expected.findPublishedById(30), actual.findPublishedById(30));
        assertEquals(expected.findFilterValues(), actual.findFilterValues());
        assertEquals(expected.size(), actual.size());
        assertEquals(expected.lastBook(), actual.lastBook());
    }

    private static BookProcessed processed(BookMetadata book, String... terms) {
        return new BookProcessed(book.bookId(), "test-node", book, List.of(terms));
    }
}
