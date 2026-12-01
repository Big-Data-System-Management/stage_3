package bdsm.search.replica;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class LocalResync implements ResyncRequester {

    private final AtomicReference<String> requestedBy = new AtomicReference<>();

    @Override
    public void requestResync(String instanceId) {
        System.err.printf("[Search] Instance %s needs a resync, but indexing cannot resend books yet: "
                + "it continues with its snapshot and queue, and books published before its queue existed may be missing%n",
                instanceId);
        requestedBy.set(instanceId);
    }

    public void completeIfRequested(IndexReplica replica) {
        String instanceId = requestedBy.getAndSet(null);
        if (instanceId != null) replica.resyncCompleted(List.of(instanceId));
    }
}
