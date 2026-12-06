package bdsm.search.architecture.domain;

import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.common.architecture.ports.ReadinessCheck;
import bdsm.search.architecture.model.IndexSnapshot;
import bdsm.search.architecture.ports.QueueMonitor;
import bdsm.search.architecture.ports.ReplicatedIndex;
import bdsm.search.architecture.ports.ResyncRequester;
import bdsm.search.architecture.ports.SnapshotStore;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

public class IndexReplica implements ReadinessCheck {

    public record Settings(String instanceId, int snapshotIntervalBooks, long snapshotMaxAgeMs, long clockMarginMs,
                           long snapshotWaitMs, long resyncTimeoutMs) {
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

    private final ReplicatedIndex index;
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
    private long resyncRequestedAt;
    private volatile long lastBookAt;
    private Long lastEmptyCheckAt;
    private Long emptySince;

    public IndexReplica(ReplicatedIndex index, SnapshotStore store, QueueMonitor queue, ResyncRequester resync,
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
        if (phase == Phase.RESYNCING) lastBookAt = clock.getAsLong();
    }

    public synchronized void subscribed() {
        subscribedAt = clock.getAsLong();
        phase = Phase.WAITING_FOR_SNAPSHOT;
    }

    public synchronized void resyncCompleted(Collection<String> instances) {
        if (phase == Phase.RESYNCING && instances.contains(settings.instanceId())) resyncDone = true;
    }

    public synchronized void tick() throws Exception {
        long now = clock.getAsLong();
        if (phase == Phase.WAITING_FOR_SNAPSHOT) loadSnapshot();
        if (phase == Phase.RESYNCING && !resyncDone) requestResyncAgainIfTimedOut();
        if (phase == Phase.RESYNCING && resyncDone) phase = Phase.CATCHING_UP;
        if (phase == Phase.CATCHING_UP || phase == Phase.READY) observeQueue(now);
        if (phase == Phase.CATCHING_UP && emptySince != null) phase = Phase.READY;
        if (phase == Phase.READY) writeSnapshotIfDue(now);
    }

    @Override
    public Readiness check() {
        Phase current = phase;
        return Readiness.of(current == Phase.READY, current.reason)
                .with("books", index.size())
                .with("last_book", index.lastBook());
    }

    @Override
    public String name() {
        return "index replica";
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
        resync.requestResync(settings.instanceId());
        resyncRequestedAt = clock.getAsLong();
        latest.ifPresent(index::restore);
        phase = Phase.RESYNCING;
    }

    private void requestResyncAgainIfTimedOut() throws Exception {
        long now = clock.getAsLong();
        long lastSign = Math.max(resyncRequestedAt, lastBookAt);
        if (now - lastSign < settings.resyncTimeoutMs()) return;
        System.err.printf("[Search] Instance %s got no books nor answer to its resync in %d ms, asking again%n",
                settings.instanceId(), settings.resyncTimeoutMs());
        resync.requestResync(settings.instanceId());
        resyncRequestedAt = now;
    }

    private void observeQueue(long checkedAt) throws Exception {
        if (!queue.isEmpty()) {
            lastEmptyCheckAt = null;
            emptySince = null;
            return;
        }
        emptySince = lastEmptyCheckAt;
        lastEmptyCheckAt = checkedAt;
    }

    private void writeSnapshotIfDue(long now) throws Exception {
        boolean enoughBooks = booksSinceSnapshot.get() >= settings.snapshotIntervalBooks();
        boolean tooOld = lastSnapshotAt == null || now - lastSnapshotAt >= settings.snapshotMaxAgeMs();
        if (!enoughBooks && !tooOld) return;
        if (emptySince == null) return;
        int pending = booksSinceSnapshot.get();
        store.save(index.snapshot(settings.instanceId(), emptySince));
        booksSinceSnapshot.addAndGet(-pending);
        lastSnapshotAt = now;
    }
}
