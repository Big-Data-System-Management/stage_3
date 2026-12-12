package bdsm.common.architecture.model.events;

import bdsm.common.infrastructure.json.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EventNodeTest {

    @Test
    void eventsCreatedWithoutNodeLeaveItToThePublisher() {
        assertNull(new BookRequested(11).node());
        assertNull(new BookDownloaded(11, "20261128/10").node());
        assertNull(new BookIndexed(11).node());
        assertNull(new IndexRebuildRequested().node());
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