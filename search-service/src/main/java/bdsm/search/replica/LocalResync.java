package bdsm.search.replica;

import java.util.concurrent.atomic.AtomicBoolean;

public class LocalResync implements ResyncRequester {

    private final AtomicBoolean requested = new AtomicBoolean();

    @Override
    public void requestResync(String instanceId) {
        System.err.printf("[Search] Instance %s needs a resync, but indexing cannot resend books yet: "
                + "it continues with its snapshot and queue, and books published before its queue existed may be missing%n",
                instanceId);
        requested.set(true);
    }

    public void completeIfRequested(IndexReplica replica) {
        if (requested.getAndSet(false)) replica.resyncCompleted();
    }
}
