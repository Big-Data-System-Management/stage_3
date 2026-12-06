package bdsm.search.infrastructure.adapters.broker;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.common.architecture.model.events.IndexResyncCompleted;
import bdsm.common.architecture.model.events.IndexResyncRequested;
import bdsm.common.infrastructure.adapters.broker.EventBus;
import bdsm.search.architecture.domain.IndexReplica;
import bdsm.search.architecture.model.IndexSnapshot;
import bdsm.search.architecture.ports.SnapshotStore;
import bdsm.search.infrastructure.adapters.memory.InMemoryIndex;
import org.apache.activemq.broker.BrokerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexResyncTest {

    private static final String URL = "vm://resync?create=false";
    private static final BookMetadata ALICE = new BookMetadata(11, "Alice", "Lewis Carroll", "en", 1865);
    private static final SnapshotStore NO_SNAPSHOTS = new SnapshotStore() {
        @Override
        public void save(IndexSnapshot snapshot) {
        }

        @Override
        public Optional<IndexSnapshot> latest() {
            return Optional.empty();
        }
    };

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private BrokerService broker;
    private EventBus search;
    private EventBus indexing;
    private InMemoryIndex index;
    private IndexReplica replica;

    @BeforeEach
    void start() throws Exception {
        broker = new BrokerService();
        broker.setBrokerName("resync");
        broker.setPersistent(false);
        broker.setUseJmx(false);
        broker.start();
        broker.waitUntilStarted();
        search = new EventBus(URL);
        indexing = new EventBus(URL);
        index = new InMemoryIndex();
        replica = new IndexReplica(index, NO_SNAPSHOTS, IndexUpdates.queueMonitor(search, "pc1-search-1"),
                IndexUpdates.resyncRequester(search), System::currentTimeMillis,
                new IndexReplica.Settings("pc1-search-1", 500, 60_000, 0, 60_000, 120_000));
    }

    @AfterEach
    void stop() throws Exception {
        search.close();
        indexing.close();
        broker.stop();
        broker.waitUntilStopped();
    }

    @Test
    @Timeout(30)
    void aReplicaWithoutSnapshotsBecomesReadyWithTheBooksResentByIndexing() throws Exception {
        answerResyncsFor(List::of);
        IndexUpdates.subscribe(search, "pc1-search-1", replica);

        assertTrue(becomesReady(10_000));

        assertEquals(List.of("pc1-search-1"), requests);
        assertEquals(Map.of("alice", Set.of(11)), index.findPostings(Set.of("alice")));
    }

    @Test
    @Timeout(30)
    void theAnswerToAnotherReplicaDoesNotMakeThisOneReady() throws Exception {
        answerResyncsFor(instance -> List.of("pc2-search-1"));
        IndexUpdates.subscribe(search, "pc1-search-1", replica);

        assertFalse(becomesReady(2_000));

        assertEquals(Readiness.of(false, "resynchronizing with indexing").with("books", 1).with("last_book", 11), replica.check());
    }

    private interface Recipients {
        List<String> of(String requester);
    }

    private void answerResyncsFor(Recipients recipients) throws Exception {
        indexing.subscribe(IndexResyncRequested.class, "indexing", 1, (request, publisher) -> {
            requests.add(request.instance());
            indexing.publish(new BookProcessed(ALICE.bookId(), "pc2", ALICE, List.of("alice")));
            publisher.publish(new IndexResyncCompleted("pc2", recipients.of(request.instance())));
        });
    }

    private boolean becomesReady(long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            replica.tick();
            if (replica.check().ready()) return true;
            Thread.sleep(50);
        }
        return false;
    }
}
