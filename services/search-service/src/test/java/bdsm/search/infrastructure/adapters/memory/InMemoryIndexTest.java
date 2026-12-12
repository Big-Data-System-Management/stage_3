package bdsm.search.infrastructure.adapters.memory;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.search.architecture.model.BookFilter;
import bdsm.search.architecture.model.BookPage;
import bdsm.search.architecture.ports.BookRepository;
import bdsm.search.architecture.ports.BookRepositoryContractTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryIndexTest extends BookRepositoryContractTest {

    private static final BookFilter NO_FILTER = new BookFilter(null, null, null);
    private static final BookMetadata HAMLET = new BookMetadata(1524, "Hamlet", "William Shakespeare", "en", 1603);

    private InMemoryIndex index;

    @Override
    protected BookRepository createRepository() {
        index = new InMemoryIndex();
        return index;
    }

    @Override
    protected void store(BookMetadata book, boolean published, String... terms) {
        if (published) index.apply(processed(book, terms));
    }

    @Test
    @Override
    protected void findPostingsReturnsBookIdsOfKnownTermsOnly() {
        Map<String, Set<Integer>> postings = index.findPostings(Set.of("alice", "mirror", "dragon"));

        assertEquals(Map.of("alice", Set.of(11, 12), "mirror", Set.of(12)), postings);
    }

    @Test
    void applyingTheSameBookTwiceChangesNothing() {
        index.apply(processed(HAMLET, "hamlet", "denmark"));
        index.apply(processed(HAMLET, "hamlet", "denmark"));

        assertEquals(Map.of("hamlet", Set.of(1524)), index.findPostings(Set.of("hamlet")));
        assertEquals(new BookPage(1, List.of(HAMLET)), index.findPublished(Set.of(1524), NO_FILTER, 0, 20));
        assertEquals(5, index.size());
    }

    @Test
    void postingsReturnedToACallerDoNotChangeWhenNewBooksArrive() {
        Set<Integer> before = index.findPostings(Set.of("alice")).get("alice");

        index.apply(processed(HAMLET, "alice"));

        assertEquals(Set.of(11, 12), before);
    }

    @Test
    void aBookIsNeverVisibleBeforeAllItsTermsAreSearchable() throws Exception {
        AtomicBoolean writing = new AtomicBoolean(true);
        ExecutorService pool = Executors.newFixedThreadPool(5);
        List<Future<Integer>> readers = new ArrayList<>();
        for (int reader = 0; reader < 4; reader++) {
            readers.add(pool.submit(() -> checkVisibleBooksAreComplete(writing)));
        }
        Future<?> writer = pool.submit(() -> {
            for (int bookId = 5000; bookId < 7000; bookId++) {
                index.apply(processed(new BookMetadata(bookId, "Book " + bookId, "Author", "en", 1900), "common", "only" + bookId));
            }
            writing.set(false);
        });

        writer.get(30, TimeUnit.SECONDS);
        int checks = 0;
        for (Future<Integer> reader : readers) checks += reader.get(30, TimeUnit.SECONDS);
        pool.shutdown();

        assertTrue(checks > 0);
        assertEquals(2000, index.findPublished(index.findPostings(Set.of("common")).get("common"), NO_FILTER, 0, 1).total());
    }

    private int checkVisibleBooksAreComplete(AtomicBoolean writing) {
        int checks = 0;
        while (writing.get()) {
            for (int bookId = 5000; bookId < 7000; bookId += 97) {
                Optional<BookMetadata> book = index.findPublishedById(bookId);
                if (book.isEmpty()) continue;
                Map<String, Set<Integer>> postings = index.findPostings(Set.of("common", "only" + bookId));
                assertTrue(postings.get("common").contains(bookId), "book " + bookId + " is visible without its common term");
                assertTrue(postings.get("only" + bookId).contains(bookId), "book " + bookId + " is visible without its own term");
                checks++;
            }
        }
        return checks;
    }

    private static BookProcessed processed(BookMetadata book, String... terms) {
        return new BookProcessed(book.bookId(), "test-node", book, List.of(terms));
    }
}
