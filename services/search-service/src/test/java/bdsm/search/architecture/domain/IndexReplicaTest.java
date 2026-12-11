package bdsm.search.architecture.domain;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.search.architecture.model.IndexSnapshot;
import bdsm.search.architecture.ports.SnapshotStore;
import bdsm.search.infrastructure.adapters.memory.InMemoryIndex;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexReplicaTest {

    private static final long MARGIN = 5_000;
    private static final long MAX_AGE = 60_000;
    private static final long WAIT = 60_000;
    private static final long RESYNC_TIMEOUT = 120_000;
    private static final BookMetadata ALICE = new BookMetadata(11, "Alice", "Lewis Carroll", "en", 1865);
    private static final BookMetadata HAMLET = new BookMetadata(1524, "Hamlet", "William Shakespeare", "en", 1603);
    private static final BookMetadata QUIJOTE = new BookMetadata(2000, "Don Quijote", "Miguel de Cervantes", "es", 1605);

    private final AtomicLong clock = new AtomicLong(100_000);
    private final AtomicBoolean queueEmpty = new AtomicBoolean(true);
    private final MemorySnapshotStore store = new MemorySnapshotStore();
    private final List<String> resyncRequests = new ArrayList<>();
    private final AtomicBoolean brokerDown = new AtomicBoolean(false);
    private InMemoryIndex index;
    private IndexReplica replica;

    @BeforeEach
    void create() {
        index = new InMemoryIndex();
        replica = new IndexReplica(index, store, queueEmpty::get, this::requestResync, clock::get,
                new IndexReplica.Settings("pc1-search-1", 2, MAX_AGE, MARGIN, WAIT, RESYNC_TIMEOUT));
    }

    private void requestResync(String instanceId) {
        if (brokerDown.get()) throw new IllegalStateException("broker unavailable");
        resyncRequests.add(instanceId);
    }

    @Test
    void aResyncCompletedForOtherReplicasDoesNotMakeThisOneReady() throws Exception {
        replica.subscribed();
        replica.tick();

        replica.resyncCompleted(List.of("pc1-search-2"));
        replica.tick();
        assertEquals("resynchronizing with indexing", replica.check().reason());

        replica.resyncCompleted(List.of("pc1-search-2", "pc1-search-1"));
        replica.tick();
        replica.tick();
        assertEquals(Readiness.of(true, "ready").with("books", 0), replica.check());
    }

    @Test
    void theOldSnapshotIsRestoredOnlyOnceTheResyncRequestHasBeenSent() throws Exception {
        store.save(snapshotOf(clock.get() - 1, ALICE));
        replica.subscribed();
        clock.addAndGet(WAIT);
        brokerDown.set(true);

        assertThrows(IllegalStateException.class, replica::tick);
        assertEquals(Readiness.of(false, "waiting for a snapshot newer than the queue").with("books", 0), replica.check());

        brokerDown.set(false);
        replica.tick();
        assertEquals(Readiness.of(false, "resynchronizing with indexing").with("books", 1).with("last_book", 11), replica.check());
        assertEquals(List.of("pc1-search-1"), resyncRequests);
    }

    @Test
    void aResyncThatNeverCompletesIsRequestedAgainAfterTheTimeout() throws Exception {
        replica.subscribed();
        replica.tick();

        clock.addAndGet(RESYNC_TIMEOUT - 1);
        replica.tick();
        assertEquals(1, resyncRequests.size());

        clock.addAndGet(1);
        replica.tick();
        assertEquals(2, resyncRequests.size());

        replica.resyncCompleted(List.of("pc1-search-1"));
        replica.tick();
        replica.tick();
        assertTrue(replica.check().ready());
    }

    @Test
    void aResyncThatKeepsSendingBooksIsNotRequestedAgainHoweverLongItTakes() throws Exception {
        replica.subscribed();
        replica.tick();

        clock.addAndGet(RESYNC_TIMEOUT - 1);
        replica.apply(processed(ALICE, "alice"));
        clock.addAndGet(RESYNC_TIMEOUT - 1);
        replica.apply(processed(HAMLET, "hamlet"));
        clock.addAndGet(RESYNC_TIMEOUT - 1);
        replica.tick();
        assertEquals(1, resyncRequests.size());

        clock.addAndGet(1);
        replica.tick();
        assertEquals(2, resyncRequests.size());
    }

    @Test
    void withoutAnySnapshotTheReplicaAsksForAResyncRightAway() throws Exception {
        replica.subscribed();

        replica.tick();

        assertEquals(List.of("pc1-search-1"), resyncRequests);
        assertEquals(Readiness.of(false, "resynchronizing with indexing").with("books", 0), replica.check());
    }

    @Test
    void afterAResyncTheReplicaIsReadyOnlyOnceTheResyncIsCompleteAndItsQueueIsEmpty() throws Exception {
        replica.subscribed();
        replica.tick();
        queueEmpty.set(false);

        replica.resyncCompleted(List.of("pc1-search-1"));
        replica.tick();
        assertEquals(Readiness.of(false, "catching up with the queue").with("books", 0), replica.check());

        queueEmpty.set(true);
        replica.tick();
        assertEquals(Readiness.of(false, "catching up with the queue").with("books", 0), replica.check());

        replica.tick();
        assertEquals(Readiness.of(true, "ready").with("books", 0), replica.check());
    }

    @Test
    void theQueueMustLookEmptyInTwoTicksInARowBecauseTheNextBookMayBeOnItsWay() throws Exception {
        replica.subscribed();
        replica.tick();
        replica.resyncCompleted(List.of("pc1-search-1"));

        replica.tick();
        queueEmpty.set(false);
        replica.tick();
        queueEmpty.set(true);
        replica.tick();
        assertFalse(replica.check().ready());

        replica.tick();
        assertTrue(replica.check().ready());
    }

    @Test
    void aSnapshotIsStampedWithTheFirstOfTheTwoEmptyChecks() throws Exception {
        becomeReadyOnANewCluster();
        replica.apply(processed(ALICE, "alice"));
        replica.apply(processed(HAMLET, "hamlet"));
        queueEmpty.set(false);
        clock.addAndGet(1_000);
        replica.tick();

        queueEmpty.set(true);
        long firstEmptyCheck = clock.addAndGet(1_000);
        replica.tick();
        assertEquals(1, store.saved.size());

        clock.addAndGet(1_000);
        replica.tick();
        assertEquals(2, store.saved.size());
        assertEquals(firstEmptyCheck, store.saved.get(1).takenAt());
    }

    @Test
    void anEmptyQueueIsNotEnoughWhileTheResyncIsRunning() throws Exception {
        replica.subscribed();

        replica.tick();
        replica.tick();

        assertFalse(replica.check().ready());
    }

    @Test
    void aResyncCompletedBeforeTheReplicaAskedForOneIsIgnored() throws Exception {
        replica.subscribed();
        replica.resyncCompleted(List.of("pc1-search-1"));

        replica.tick();
        replica.tick();

        assertEquals("resynchronizing with indexing", replica.check().reason());
    }

    @Test
    void theResyncIsRequestedOnlyOnce() throws Exception {
        replica.subscribed();

        replica.tick();
        replica.tick();
        replica.tick();

        assertEquals(1, resyncRequests.size());
    }

    @Test
    void withOnlyOldSnapshotsTheReplicaWaitsThenLoadsTheLatestAndAsksForAResync() throws Exception {
        store.save(snapshotOf(clock.get() - 1, ALICE));
        replica.subscribed();

        clock.addAndGet(WAIT - 1);
        replica.tick();
        assertEquals("waiting for a snapshot newer than the queue", replica.check().reason());
        assertEquals(List.of(), resyncRequests);

        clock.addAndGet(1);
        replica.tick();
        assertEquals(Readiness.of(false, "resynchronizing with indexing").with("books", 1).with("last_book", 11), replica.check());
        assertEquals(List.of("pc1-search-1"), resyncRequests);
    }

    @Test
    void aSnapshotTakenBeforeTheQueueExistedIsNotEnough() throws Exception {
        store.save(snapshotOf(clock.get() - 1, ALICE));
        replica.subscribed();

        replica.tick();

        assertEquals(Readiness.of(false, "waiting for a snapshot newer than the queue").with("books", 0), replica.check());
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
        replica.tick();

        assertEquals(Readiness.of(true, "ready").with("books", 3).with("last_book", 1524), replica.check());
        assertEquals(Map.of("alice", Set.of(11)), index.findPostings(Set.of("alice")));
        assertEquals(List.of(), resyncRequests);
    }

    @Test
    void onceReadyTheReplicaStaysReadyWhileItsQueueRefills() throws Exception {
        becomeReadyOnANewCluster();

        queueEmpty.set(false);
        replica.tick();

        assertTrue(replica.check().ready());
    }

    @Test
    void aReadyReplicaWritesASnapshotRightAwaySoThatNewNodesCanJoin() throws Exception {
        replica.apply(processed(ALICE, "alice"));

        becomeReadyOnANewCluster();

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
        becomeReadyOnANewCluster();
        replica.apply(processed(ALICE, "alice"));
        replica.apply(processed(HAMLET, "hamlet"));

        queueEmpty.set(false);
        clock.addAndGet(1_000);
        replica.tick();
        assertEquals(1, store.saved.size());

        queueEmpty.set(true);
        replica.tick();
        assertEquals(1, store.saved.size());

        replica.tick();
        assertEquals(2, store.saved.size());
        assertEquals(2, store.saved.get(1).books().size());
    }

    @Test
    void anIdleReplicaRefreshesItsSnapshotWhenItGetsTooOld() throws Exception {
        becomeReadyOnANewCluster();

        clock.addAndGet(MAX_AGE - 1);
        replica.tick();
        assertEquals(1, store.saved.size());

        clock.addAndGet(1);
        replica.tick();
        assertEquals(2, store.saved.size());
    }

    private void becomeReadyOnANewCluster() throws Exception {
        replica.subscribed();
        replica.tick();
        replica.resyncCompleted(List.of("pc1-search-1"));
        replica.tick();
        replica.tick();
        assertTrue(replica.check().ready());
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
