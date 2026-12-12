package bdsm.indexing.infrastructure.adapters.broker;

import bdsm.common.architecture.model.TaskResult;
import bdsm.common.architecture.model.events.IndexResyncCompleted;
import bdsm.common.architecture.model.events.IndexResyncRequested;
import bdsm.common.architecture.ports.Publisher;
import bdsm.common.infrastructure.log.TaskLog;
import bdsm.indexing.architecture.operations.ResyncIndex;
import bdsm.indexing.architecture.ports.IndexWriter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class ResyncHandler implements AutoCloseable {

    private static final long RETRY_PAUSE_MS = 5_000;

    private final ResyncIndex resyncIndex;
    private final IndexWriter writer;
    private final Publisher completions;
    private final long gatherMs;
    private final TaskLog taskLog;
    private final Set<String> pending = new LinkedHashSet<>();
    private final Thread worker = new Thread(this::serve, "index-resync");
    private volatile boolean closed;

    public ResyncHandler(ResyncIndex resyncIndex, IndexWriter writer, Publisher completions, long gatherMs) {
        this(resyncIndex, writer, completions, gatherMs, TaskLog.fromConfig("indexing-service"));
    }

    public ResyncHandler(ResyncIndex resyncIndex, IndexWriter writer, Publisher completions, long gatherMs, TaskLog taskLog) {
        this.taskLog = taskLog;
        this.resyncIndex = resyncIndex;
        this.writer = writer;
        this.completions = completions;
        this.gatherMs = gatherMs;
        worker.setDaemon(true);
    }

    public void onResyncRequested(IndexResyncRequested event, Publisher publisher) {
        String instance = event.instance();
        if (instance == null || instance.isBlank()) {
            System.err.println("[Indexing] Resync request without an instance ignored, sent by node " + event.node());
            return;
        }
        synchronized (pending) {
            pending.add(instance);
            pending.notifyAll();
        }
    }

    public void start() {
        worker.start();
    }

    public void resyncPending() throws Exception {
        List<String> instances;
        synchronized (pending) {
            if (pending.isEmpty()) return;
            instances = List.copyOf(pending);
            pending.clear();
        }
        long start = System.nanoTime();
        ResyncIndex.Result result;
        try {
            result = resyncIndex.execute(writer);
            completions.publish(new IndexResyncCompleted(instances));
        } catch (Exception e) {
            synchronized (pending) {
                pending.addAll(instances);
            }
            taskLog.record("resync", null, TaskResult.ERROR, start);
            throw e;
        }
        taskLog.record("resync", null, TaskResult.OK, start);
        if (!result.unreadable().isEmpty()) {
            System.err.printf("[Indexing] Resync for %s skipped %d books that could not be read: %s%n",
                    instances, result.unreadable().size(), result.unreadable());
        }
        System.out.printf(Locale.ROOT, "[Indexing] Resync for %s: %d books republished in %.1f s%n",
                instances, result.republished(), (System.nanoTime() - start) / 1e9);
    }

    @Override
    public void close() {
        closed = true;
        worker.interrupt();
    }

    private void serve() {
        while (!closed) {
            try {
                awaitRequest();
                Thread.sleep(gatherMs);
                resyncPending();
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                System.err.println("[Indexing] Resync failed, it is retried in " + RETRY_PAUSE_MS + " ms: " + e.getMessage());
                try {
                    Thread.sleep(RETRY_PAUSE_MS);
                } catch (InterruptedException interrupted) {
                    return;
                }
            }
        }
    }

    private void awaitRequest() throws InterruptedException {
        synchronized (pending) {
            while (pending.isEmpty()) pending.wait();
        }
    }
}
