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

    static String queueGroup(String instanceId) {
        return "search-" + instanceId.replace('.', '-');
    }
}
