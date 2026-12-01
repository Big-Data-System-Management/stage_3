package bdsm.indexing.events;

import bdsm.common.datalake.TimeHierarchyDatalake;
import bdsm.common.events.BookProcessed;
import bdsm.common.events.IndexResyncCompleted;
import bdsm.common.events.IndexResyncRequested;
import bdsm.common.events.Publisher;
import bdsm.common.model.Book;
import bdsm.common.text.Tokenizer;
import bdsm.indexing.application.BookStore;
import bdsm.indexing.application.IndexBook;
import bdsm.indexing.application.ResyncIndex;
import bdsm.indexing.datalake.LocalBookStore;
import bdsm.indexing.index.EventIndexWriter;
import jakarta.jms.JMSException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResyncHandlerTest {

    private static final String MISSING_LOCATION = "20260101/00";

    @TempDir
    Path root;

    private final List<Object> sent = new ArrayList<>();
    private final List<Object> inTransaction = new ArrayList<>();
    private BookStore books;

    @BeforeEach
    void setUp() throws Exception {
        books = new LocalBookStore(new TimeHierarchyDatalake(root));
    }

    @Test
    void republishesEveryStoredBookOutsideTheTransactionAndThenConfirmsTheResyncToTheInstance() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        store(new Book(2, "Title: Two\n", "second"));
        List<Object> order = new ArrayList<>();

        handler(books, event -> { sent.add(event); order.add(event); })
                .onResyncRequested(new IndexResyncRequested("pc1", "pc1-search-1"), event -> { inTransaction.add(event); order.add(event); });

        assertEquals(List.of(1, 2), sent.stream().map(event -> ((BookProcessed) event).bookId()).toList());
        assertEquals(1, inTransaction.size());
        assertEquals(List.of("pc1-search-1"), ((IndexResyncCompleted) inTransaction.get(0)).instances());
        assertTrue(order.get(order.size() - 1) instanceof IndexResyncCompleted);
    }

    @Test
    void aBookThatCannotBeReadIsSkippedAndTheResyncStillCompletes() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        BookStore withAMissingBook = new BookStore() {
            @Override
            public Book read(String location, int bookId) throws IOException {
                return books.read(location, bookId);
            }

            @Override
            public SortedMap<Integer, String> locations() throws IOException {
                SortedMap<Integer, String> locations = books.locations();
                locations.put(99, MISSING_LOCATION);
                return locations;
            }
        };

        handler(withAMissingBook, sent::add).onResyncRequested(new IndexResyncRequested("pc1", "pc1-search-1"), inTransaction::add);

        assertEquals(List.of(1), sent.stream().map(event -> ((BookProcessed) event).bookId()).toList());
        assertEquals(1, inTransaction.size());
    }

    @Test
    void withAnEmptyDatalakeTheResyncCompletesAtOnce() throws Exception {
        handler(books, sent::add).onResyncRequested(new IndexResyncRequested("pc1", "pc1-search-1"), inTransaction::add);

        assertTrue(sent.isEmpty());
        assertEquals(List.of("pc1-search-1"), ((IndexResyncCompleted) inTransaction.get(0)).instances());
    }

    @Test
    void ifABookCannotBeSentTheResyncFailsWithoutConfirmingIt() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        Publisher brokerDown = event -> {
            throw new JMSException("broker down");
        };

        assertThrows(IllegalStateException.class, () -> handler(books, brokerDown)
                .onResyncRequested(new IndexResyncRequested("pc1", "pc1-search-1"), inTransaction::add));

        assertTrue(inTransaction.isEmpty());
    }

    @Test
    void aRequestWithoutAnInstanceIsIgnored() throws Exception {
        store(new Book(1, "Title: One\n", "first"));

        handler(books, sent::add).onResyncRequested(new IndexResyncRequested("pc1", " "), inTransaction::add);

        assertTrue(sent.isEmpty());
        assertTrue(inTransaction.isEmpty());
    }

    private static ResyncHandler handler(BookStore store, Publisher direct) {
        return new ResyncHandler(new ResyncIndex(store, new IndexBook(store, new Tokenizer())), new EventIndexWriter(direct, "pc2"));
    }

    private void store(Book book) throws Exception {
        new TimeHierarchyDatalake(root).store(book);
    }
}
