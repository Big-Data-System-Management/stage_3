package bdsm.search.events;

import bdsm.common.events.BookProcessed;
import bdsm.common.events.EventBus;
import bdsm.search.repository.InMemoryIndex;
import jakarta.jms.JMSException;

public final class IndexUpdates {

    private IndexUpdates() {
    }

    public static void subscribe(EventBus events, String instanceId, InMemoryIndex index) throws JMSException {
        events.subscribe(BookProcessed.class, queueGroup(instanceId), 1, (event, publisher) -> index.apply(event));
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
