package bdsm.search.infrastructure.adapters.broker;

import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.common.architecture.model.events.IndexResyncCompleted;
import bdsm.common.architecture.model.events.IndexResyncRequested;
import bdsm.common.infrastructure.adapters.broker.EventBus;
import bdsm.search.architecture.domain.IndexReplica;
import bdsm.search.architecture.ports.QueueMonitor;
import bdsm.search.architecture.ports.ResyncRequester;
import jakarta.jms.JMSException;

import java.util.List;

public final class IndexUpdates {

    private IndexUpdates() {
    }

    public static void subscribe(EventBus events, String instanceId, IndexReplica replica) throws JMSException {
        String group = queueGroup(instanceId);
        events.subscribe(BookProcessed.class, group, 1, (event, publisher) -> replica.apply(event));
        events.subscribe(IndexResyncCompleted.class, group, 1, (event, publisher) ->
                replica.resyncCompleted(event.instances() == null ? List.of() : event.instances()));
        replica.subscribed();
    }

    public static ResyncRequester resyncRequester(EventBus events) {
        return instanceId -> events.publish(new IndexResyncRequested(instanceId));
    }

    public static QueueMonitor queueMonitor(EventBus events, String instanceId) {
        return () -> events.isQueueEmpty(BookProcessed.class, queueGroup(instanceId));
    }

    public static String requireInstanceId(String instanceId) {
        if (instanceId == null || instanceId.isBlank()) {
            throw new IllegalStateException(
                    "INSTANCE_ID is required with INDEX_BACKEND=memory, because it names the queue of this search instance");
        }
        return instanceId.strip();
    }

    static String queueGroup(String instanceId) {
        return "search-" + instanceId.replace('.', '-');
    }
}
