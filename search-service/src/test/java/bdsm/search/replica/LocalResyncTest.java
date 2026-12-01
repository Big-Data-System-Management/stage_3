package bdsm.search.replica;

import bdsm.search.readiness.Readiness;
import bdsm.search.repository.InMemoryIndex;
import bdsm.search.repository.IndexSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalResyncTest {

    private static final SnapshotStore NO_SNAPSHOTS = new SnapshotStore() {
        @Override
        public void save(IndexSnapshot snapshot) {
        }

        @Override
        public Optional<IndexSnapshot> latest() {
            return Optional.empty();
        }
    };

    private final LocalResync resync = new LocalResync();
    private final IndexReplica replica = new IndexReplica(new InMemoryIndex(), NO_SNAPSHOTS, () -> true,
            resync, () -> 100_000L, new IndexReplica.Settings("pc1-search-1", 500, 60_000, 5_000, 60_000, 120_000));

    @Test
    void aNewClusterWithoutSnapshotsBecomesReadyAlthoughIndexingCannotResyncYet() throws Exception {
        replica.subscribed();
        replica.tick();
        assertEquals(new Readiness(false, "resynchronizing with indexing", 0, null), replica.check());

        resync.completeIfRequested(replica);
        replica.tick();
        replica.tick();

        assertEquals(new Readiness(true, "ready", 0, null), replica.check());
    }

    @Test
    void nothingIsCompletedBeforeTheReplicaAsksForAResync() throws Exception {
        replica.subscribed();

        resync.completeIfRequested(replica);
        replica.tick();
        resync.completeIfRequested(replica);
        replica.tick();
        replica.tick();

        assertEquals(new Readiness(true, "ready", 0, null), replica.check());
    }
}
