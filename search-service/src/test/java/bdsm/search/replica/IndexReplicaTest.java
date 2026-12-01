package bdsm.search.replica;

import bdsm.common.events.BookProcessed;
import bdsm.common.model.BookMetadata;
import bdsm.search.readiness.Readiness;
import bdsm.search.repository.InMemoryIndex;
import bdsm.search.repository.IndexSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexReplicaTest {

    private static final long MARGIN = 5_000;
    private static final long MAX_AGE = 60_000;
    private static final BookMetadata ALICE = new BookMetadata(11, "Alice", "Lewis Carroll", "en", 1865);
    private static final BookMetadata HAMLET = new BookMetadata(1524, "Hamlet", "William Shakespeare", "en", 1603);
    private static final BookMetadata QUIJOTE = new BookMetadata(2000, "Don Quijote", "Miguel de Cervantes", "es", 1605);

    private final AtomicLong clock = new AtomicLong(100_000);
    private final AtomicBoolean queueEmpty = new AtomicBoolean(true);
    private final MemorySnapshotStore store = new MemorySnapshotStore();
    private InMemoryIndex index;
    private IndexReplica replica;

    @BeforeEach
    void create() {
        index = new InMemoryIndex();
        replica = new IndexReplica(index, store, queueEmpty::get, clock::get,
                new IndexReplica.Settings("pc1-search-1", 2, MAX_AGE, MARGIN));
    }

    @Test
    void onANewClusterWithoutSnapshotsTheReplicaStartsEmptyAndIsReadyWhenItsQueueIsEmpty() throws Exception {
        replica.subscribed();
        queueEmpty.set(false);

        replica.tick();
        assertEquals(new Readiness(false, "catching up with the queue", 0, null), replica.check());

        queueEmpty.set(true);
        replica.tick();
        assertEquals(new Readiness(true, "ready", 0, null), replica.check());
    }

    @Test
    void aSnapshotTakenBeforeTheQueueExistedIsNotEnough() throws Exception {
        store.save(snapshotOf(clock.get() - 1, ALICE));
        replica.subscribed();

        replica.tick();

        assertEquals(new Readiness(false, "waiting for a snapshot newer than the queue", 0, null), replica.check());
    }

    @Test
    void aSnapshotWithinTheClockMarginIsNotEnoughEither() throws Exception {
        replica.subscribed();
        store.save(snapshotOf(clock.get() + MARGIN - 1, ALICE));

        replica.tick();

        assertFalse(replica.check().ready());
    }

    @Test
    void theReplicaLoadsTheFirstSnapshotNewerThanItsQueueAndKeepsTheBooksAppliedMeanwhile() throws Exception {
        store.save(snapshotOf(clock.get() - 1, ALICE));
        replica.subscribed();
        replica.apply(processed(HAMLET, "hamlet"));
        replica.tick();

        store.save(snapshotOf(clock.get() + MARGIN, ALICE, QUIJOTE));
        replica.tick();

        assertEquals(new Readiness(true, "ready", 3, 1524), replica.check());
        assertEquals(Map.of("alice", Set.of(11)), index.findPostings(Set.of("alice")));
    }

    @Test
    void onceReadyTheReplicaStaysReadyWhileItsQueueRefills() throws Exception {
        replica.subscribed();
        replica.tick();

        queueEmpty.set(false);
        replica.tick();

        assertTrue(replica.check().ready());
    }

    @Test
    void aReadyReplicaWritesASnapshotRightAwaySoThatNewNodesCanJoin() throws Exception {
        replica.subscribed();
        replica.apply(processed(ALICE, "alice"));

        replica.tick();

        assertEquals(1, store.saved.size());
        assertEquals("pc1-search-1", store.saved.get(0).instance());
        assertEquals(clock.get(), store.saved.get(0).takenAt());
        assertEquals(1, store.saved.get(0).books().size());
    }

    @Test
    void aReplicaThatIsNotReadyNeverWritesASnapshot() throws Exception {
        store.save(snapshotOf(clock.get() - 1, ALICE));
        replica.subscribed();
        replica.apply(processed(HAMLET, "hamlet"));
        replica.apply(processed(QUIJOTE, "quijote"));

        replica.tick();

        assertEquals(1, store.saved.size());
    }

    @Test
    void aSnapshotIsWrittenEveryIntervalOfBooksOnlyWhenTheQueueIsEmpty() throws Exception {
        replica.subscribed();
        replica.tick();
        replica.apply(processed(ALICE, "alice"));
        replica.apply(processed(HAMLET, "hamlet"));

        queueEmpty.set(false);
        clock.addAndGet(1_000);
        replica.tick();
        assertEquals(1, store.saved.size());

        queueEmpty.set(true);
        replica.tick();
        assertEquals(2, store.saved.size());
        assertEquals(2, store.saved.get(1).books().size());
    }

    @Test
    void anIdleReplicaRefreshesItsSnapshotWhenItGetsTooOld() throws Exception {
        replica.subscribed();
        replica.tick();

        clock.addAndGet(MAX_AGE - 1);
        replica.tick();
        assertEquals(1, store.saved.size());

        clock.addAndGet(1);
        replica.tick();
        assertEquals(2, store.saved.size());
    }

    private static IndexSnapshot snapshotOf(long takenAt, BookMetadata... books) {
        InMemoryIndex source = new InMemoryIndex();
        for (BookMetadata book : books) source.apply(processed(book, book.title().toLowerCase().split(" ")[0]));
        return source.snapshot("pc2-search-1", takenAt);
    }

    private static BookProcessed processed(BookMetadata book, String... terms) {
        return new BookProcessed(book.bookId(), "test-node", book, List.of(terms));
    }

    private static final class MemorySnapshotStore implements SnapshotStore {

        private final List<IndexSnapshot> saved = new ArrayList<>();

        @Override
        public void save(IndexSnapshot snapshot) {
            saved.add(snapshot);
        }

        @Override
        public Optional<IndexSnapshot> latest() {
            return saved.stream().max((first, second) -> Long.compare(first.takenAt(), second.takenAt()));
        }
    }
}
