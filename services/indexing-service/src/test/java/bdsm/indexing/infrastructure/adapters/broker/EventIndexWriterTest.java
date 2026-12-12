package bdsm.indexing.infrastructure.adapters.broker;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.indexing.architecture.ports.RebuildNotSupportedException;
import jakarta.jms.JMSException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EventIndexWriterTest {

    private static final BookMetadata ALICE = new BookMetadata(11, "Alice", "Lewis Carroll", "en", 1865);

    private final List<Object> published = new ArrayList<>();
    private final EventIndexWriter writer = new EventIndexWriter(published::add, "pc2");

    @Test
    void publishesTheProcessedBookWithItsNodeMetadataAndTerms() {
        writer.index(ALICE, "20261130/10", Set.of("alice", "rabbit"));

        assertEquals(1, published.size());
        BookProcessed book = (BookProcessed) published.get(0);
        assertEquals(11, book.bookId());
        assertEquals("pc2", book.node());
        assertEquals(ALICE, book.metadata());
        assertEquals(Set.of("alice", "rabbit"), Set.copyOf(book.terms()));
    }

    @Test
    void neverReportsABookAsPublishedSoARedeliveredBookIsSentAgain() {
        writer.index(ALICE, "20261130/10", Set.of("alice"));

        assertFalse(writer.isPublished(11));
    }

    @Test
    void aBookThatCannotBePublishedFailsTheIndexing() {
        EventIndexWriter failing = new EventIndexWriter(event -> {
            throw new JMSException("broker down");
        }, "pc2");

        assertThrows(IllegalStateException.class, () -> failing.index(ALICE, "20261130/10", Set.of("alice")));
    }

    @Test
    void doesNotSupportTheIndexRebuild() {
        assertThrows(RebuildNotSupportedException.class, () -> writer.rebuild(staging -> { }));
    }
}
