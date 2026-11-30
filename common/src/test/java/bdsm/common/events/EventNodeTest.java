package bdsm.common.events;

import bdsm.common.config.Config;
import bdsm.common.json.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EventNodeTest {

    @Test
    void eventsCarryTheNodeThatCreatesThem() {
        String node = Config.nodeId();

        assertEquals(node, new BookRequested(11).node());
        assertEquals(node, new BookDownloaded(11, "20261128/10").node());
        assertEquals(node, new BookIndexed(11).node());
        assertEquals(node, new IndexRebuildRequested().node());
    }

    @Test
    void writesTheNodeInTheJson() {
        String json = Json.GSON.toJson(new BookDownloaded(11, "20261128/10", "pc1"));

        assertEquals("{\"book_id\":11,\"path\":\"20261128/10\",\"node\":\"pc1\"}", json);
    }

    @Test
    void readsEventsWithoutNode() {
        BookIndexed event = Json.GSON.fromJson("{\"book_id\":11}", BookIndexed.class);

        assertEquals(11, event.bookId());
        assertNull(event.node());
    }
}