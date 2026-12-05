package bdsm.indexing.infrastructure.adapters.broker;

import bdsm.common.architecture.domain.Tokenizer;
import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.common.architecture.model.events.IndexResyncCompleted;
import bdsm.common.architecture.model.events.IndexResyncRequested;
import bdsm.common.architecture.ports.Datalake;
import bdsm.common.architecture.ports.Publisher;
import bdsm.common.infrastructure.adapters.datalake.TimeHierarchyDatalake;
import bdsm.indexing.architecture.operations.IndexBook;
import bdsm.indexing.architecture.operations.ResyncIndex;
import jakarta.jms.JMSException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResyncHandlerTest {

    private static final String MISSING_LOCATION = "20260101/00";

    @TempDir
    Path root;

    private final List<Object> sent = new CopyOnWriteArrayList<>();
    private final List<Object> inTransaction = new ArrayList<>();
    private Datalake books;

    @BeforeEach
    void setUp() throws Exception {
        books = new TimeHierarchyDatalake(root);
    }

    @Test
    void aRequestIsOnlyRecordedSoItsMessageIsAcknowledgedAtOnce() throws Exception {
        store(new Book(1, "Title: One\n", "first"));

        handler(books, sent::add).onResyncRequested(request("pc1-search-1"), inTransaction::add);

        assertTrue(sent.isEmpty());
        assertTrue(inTransaction.isEmpty());
    }

    @Test
    void requestsOfSeveralInstancesAreAnsweredByOneRepublicationAndOneCompletion() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        store(new Book(2, "Title: Two\n", "second"));
        ResyncHandler handler = handler(books, sent::add);
        handler.onResyncRequested(request("pc1-search-1"), inTransaction::add);
        handler.onResyncRequested(request("pc2-search-1"), inTransaction::add);
        handler.onResyncRequested(request("pc1-search-1"), inTransaction::add);

        handler.resyncPending();

        assertEquals(List.of(1, 2), bookIds());
        assertEquals(List.of(new IndexResyncCompleted("pc2", List.of("pc1-search-1", "pc2-search-1"))), completions());
        assertTrue(sent.get(sent.size() - 1) instanceof IndexResyncCompleted);
        assertTrue(inTransaction.isEmpty());
    }

    @Test
    void aRequestThatArrivesDuringAResyncIsAnsweredByTheNextOne() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        ResyncHandler[] handler = new ResyncHandler[1];
        AtomicBoolean asked = new AtomicBoolean();
        handler[0] = handler(books, event -> {
            sent.add(event);
            if (event instanceof BookProcessed && !asked.getAndSet(true)) {
                handler[0].onResyncRequested(request("pc2-search-1"), inTransaction::add);
            }
        });
        handler[0].onResyncRequested(request("pc1-search-1"), inTransaction::add);

        handler[0].resyncPending();
        handler[0].resyncPending();

        assertEquals(List.of(1, 1), bookIds());
        assertEquals(List.of(new IndexResyncCompleted("pc2", List.of("pc1-search-1")),
                new IndexResyncCompleted("pc2", List.of("pc2-search-1"))), completions());
    }

    @Test
    void aFailedResyncKeepsItsInstancesForTheNextAttempt() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        AtomicBoolean brokerDown = new AtomicBoolean(true);
        ResyncHandler handler = handler(books, event -> {
            if (brokerDown.get()) throw new JMSException("broker down");
            sent.add(event);
        });
        handler.onResyncRequested(request("pc1-search-1"), inTransaction::add);

        assertThrows(IllegalStateException.class, handler::resyncPending);
        assertTrue(sent.isEmpty());

        brokerDown.set(false);
        handler.resyncPending();

        assertEquals(List.of(1), bookIds());
        assertEquals(List.of(new IndexResyncCompleted("pc2", List.of("pc1-search-1"))), completions());
    }

    @Test
    void aBookThatCannotBeReadIsSkippedAndTheResyncStillCompletes() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        Datalake withAMissingBook = new Datalake() {
            @Override
            public String store(Book book) throws IOException {
                return books.store(book);
            }

            @Override
            public Optional<String> locate(int bookId) throws IOException {
                return books.locate(bookId);
            }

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

            @Override
            public void checkAvailable() throws IOException {
                books.checkAvailable();
            }
        };
        ResyncHandler handler = handler(withAMissingBook, sent::add);
        handler.onResyncRequested(request("pc1-search-1"), inTransaction::add);

        handler.resyncPending();

        assertEquals(List.of(1), bookIds());
        assertEquals(1, completions().size());
    }

    @Test
    void withAnEmptyDatalakeTheResyncCompletesAtOnce() throws Exception {
        ResyncHandler handler = handler(books, sent::add);
        handler.onResyncRequested(request("pc1-search-1"), inTransaction::add);

        handler.resyncPending();

        assertEquals(List.of(new IndexResyncCompleted("pc2", List.of("pc1-search-1"))), sent);
    }

    @Test
    void withoutRequestsNothingIsPublished() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        ResyncHandler handler = handler(books, sent::add);
        handler.onResyncRequested(request(" "), inTransaction::add);

        handler.resyncPending();

        assertTrue(sent.isEmpty());
    }

    @Test
    void onceStartedItAnswersRequestsByItself() throws Exception {
        store(new Book(1, "Title: One\n", "first"));
        try (ResyncHandler handler = handler(books, sent::add)) {
            handler.start();
            handler.onResyncRequested(request("pc1-search-1"), inTransaction::add);

            long deadline = System.currentTimeMillis() + 5_000;
            while (completions().isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(10);
        }

        assertEquals(List.of(new IndexResyncCompleted("pc2", List.of("pc1-search-1"))), completions());
    }

    private static IndexResyncRequested request(String instance) {
        return new IndexResyncRequested("pc1", instance);
    }

    private static ResyncHandler handler(Datalake store, Publisher direct) {
        Publisher completions = event -> direct.publish(new IndexResyncCompleted("pc2", ((IndexResyncCompleted) event).instances()));
        return new ResyncHandler(new ResyncIndex(store, new IndexBook(store, new Tokenizer())),
                new EventIndexWriter(direct, "pc2"), completions, 0);
    }

    private List<Integer> bookIds() {
        return sent.stream().filter(BookProcessed.class::isInstance).map(event -> ((BookProcessed) event).bookId()).toList();
    }

    private List<IndexResyncCompleted> completions() {
        return sent.stream().filter(IndexResyncCompleted.class::isInstance).map(IndexResyncCompleted.class::cast).toList();
    }

    private void store(Book book) throws Exception {
        books.store(book);
    }
}
