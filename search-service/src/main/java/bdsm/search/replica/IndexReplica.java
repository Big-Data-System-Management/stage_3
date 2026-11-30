package bdsm.search.replica;

import bdsm.common.events.BookProcessed;
import bdsm.search.repository.InMemoryIndex;
import bdsm.search.readiness.Readiness;
import bdsm.search.readiness.ReadinessCheck;
import bdsm.search.repository.IndexSnapshot;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

public class IndexReplica implements ReadinessCheck {

    public record Settings(String instanceId, int snapshotIntervalBooks, long snapshotMaxAgeMs, long clockMarginMs,
                           long snapshotWaitMs) {
    }

    private enum Phase {
        SUBSCRIBING("subscribing to index updates"),
        WAITING_FOR_SNAPSHOT("waiting for a snapshot newer than the queue"),
        RESYNCING("resynchronizing with indexing"),
        CATCHING_UP("catching up with the queue"),
        READY("ready");

        private final String reason;

        Phase(String reason) {
            this.reason = reason;
        }
    }

    private final InMemoryIndex index;
    private final SnapshotStore store;
    private final QueueMonitor queue;
    private final ResyncRequester resync;
    private final LongSupplier clock;
    private final Settings settings;
    private final AtomicInteger booksSinceSnapshot = new AtomicInteger();
    private volatile Phase phase = Phase.SUBSCRIBING;
    private long subscribedAt;
    private Long lastSnapshotAt;
    private boolean resyncDone;

    public IndexReplica(InMemoryIndex index, SnapshotStore store, QueueMonitor queue, ResyncRequester resync,
                        LongSupplier clock, Settings settings) {
        this.index = index;
        this.store = store;
        this.queue = queue;
        this.resync = resync;
        this.clock = clock;
        this.settings = settings;
    }

    public void apply(BookProcessed book) {
        index.apply(book);
        booksSinceSnapshot.incrementAndGet();
    }

    public synchronized void subscribed() {
        subscribedAt = clock.getAsLong();
        phase = Phase.WAITING_FOR_SNAPSHOT;
    }

    public synchronized void resyncCompleted() {
        if (phase == Phase.RESYNCING) resyncDone = true;
    }

    public synchronized void tick() throws Exception {
        if (phase == Phase.WAITING_FOR_SNAPSHOT) loadSnapshot();
        if (phase == Phase.RESYNCING && resyncDone) phase = Phase.CATCHING_UP;
        if (phase == Phase.CATCHING_UP && queue.isEmpty()) phase = Phase.READY;
        if (phase == Phase.READY) writeSnapshotIfDue();
    }

    @Override
    public Readiness check() {
        Phase current = phase;
        return new Readiness(current == Phase.READY, current.reason, index.size(), index.lastBook());
    }

    private void loadSnapshot() throws Exception {
        Optional<IndexSnapshot> latest = store.latest();
        if (latest.isPresent() && latest.get().takenAt() >= subscribedAt + settings.clockMarginMs()) {
            index.restore(latest.get());
            phase = Phase.CATCHING_UP;
            return;
        }
        boolean waitedEnough = clock.getAsLong() - subscribedAt >= settings.snapshotWaitMs();
        if (latest.isPresent() && !waitedEnough) return;
        latest.ifPresent(index::restore);
        resync.requestResync(settings.instanceId());
        phase = Phase.RESYNCING;
    }

    private void writeSnapshotIfDue() throws Exception {
        long now = clock.getAsLong();
        boolean enoughBooks = booksSinceSnapshot.get() >= settings.snapshotIntervalBooks();
        boolean tooOld = lastSnapshotAt == null || now - lastSnapshotAt >= settings.snapshotMaxAgeMs();
        if (!enoughBooks && !tooOld) return;
        if (!queue.isEmpty()) return;
        int pending = booksSinceSnapshot.get();
        store.save(index.snapshot(settings.instanceId(), now));
        booksSinceSnapshot.addAndGet(-pending);
        lastSnapshotAt = now;
    }
}
