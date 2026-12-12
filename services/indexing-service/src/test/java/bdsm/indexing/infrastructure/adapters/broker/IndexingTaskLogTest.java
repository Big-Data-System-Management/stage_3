package bdsm.indexing.infrastructure.adapters.broker;

import bdsm.common.architecture.domain.Tokenizer;
import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.model.events.BookDownloaded;
import bdsm.common.architecture.model.events.IndexRebuildRequested;
import bdsm.common.architecture.model.events.IndexResyncRequested;
import bdsm.common.architecture.ports.Datalake;
import bdsm.common.architecture.ports.Publisher;
import bdsm.common.infrastructure.adapters.datalake.TimeHierarchyDatalake;
import bdsm.common.infrastructure.log.TaskLog;
import bdsm.indexing.architecture.operations.IndexBook;
import bdsm.indexing.architecture.operations.RebuildIndex;
import bdsm.indexing.architecture.operations.ResyncIndex;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexingTaskLogTest {

    private static final Publisher IGNORED = event -> {
    };

    @TempDir
    Path root;

    private final List<String> lines = new ArrayList<>();
    private final TaskLog taskLog = new TaskLog("pc2", "pc2-indexing-1", "indexing", lines::add);
    private Datalake books;
    private IndexBook indexBook;
    private IndexingHandlers handlers;

    @BeforeEach
    void setUp() throws Exception {
        books = new TimeHierarchyDatalake(root);
        indexBook = new IndexBook(books, new Tokenizer());
        InMemoryDatamart datamart = new InMemoryDatamart();
        handlers = new IndexingHandlers(indexBook, new RebuildIndex(books, indexBook), publisher -> datamart, taskLog);
    }

    private void assertLines(String... expected) {
        assertEquals(expected.length, lines.size(), lines.toString());
        for (int i = 0; i < expected.length; i++) {
            String pattern = "node=pc2 instance=pc2-indexing-1 role=indexing " + expected[i] + " ms=\\d+";
            assertTrue(lines.get(i).matches(pattern), lines.get(i) + " does not match " + pattern);
        }
    }

    @Test
    void aBookIndexedNowIsOkAndARepeatedOneIsSkipped() throws Exception {
        String location = books.store(new Book(11, "Title: Alice", "rabbit hole"));

        handlers.onBookDownloaded(new BookDownloaded(11, location), IGNORED);
        handlers.onBookDownloaded(new BookDownloaded(11, location), IGNORED);

        assertLines("task=index book=11 result=ok", "task=index book=11 result=skipped");
    }

    @Test
    void aBookThatCannotBeReadIsAnErrorAndStillPropagates() {
        assertThrows(IOException.class, () -> handlers.onBookDownloaded(new BookDownloaded(12, "20260101/00"), IGNORED));

        assertLines("task=index book=12 result=error");
    }

    @Test
    void aRebuildIsOk() throws Exception {
        books.store(new Book(11, "Title: Alice", "rabbit hole"));

        handlers.onRebuildRequested(new IndexRebuildRequested(), IGNORED);

        assertLines("task=rebuild book=- result=ok");
    }

    @Test
    void anIgnoredRebuildIsSkipped() throws Exception {
        IndexingHandlers eventHandlers = new IndexingHandlers(indexBook, new RebuildIndex(books, indexBook),
                publisher -> new EventIndexWriter(publisher, "pc2"), taskLog);

        eventHandlers.onRebuildRequested(new IndexRebuildRequested(), IGNORED);

        assertLines("task=rebuild book=- result=skipped");
    }

    @Test
    void aResyncIsOk() throws Exception {
        books.store(new Book(11, "Title: Alice", "rabbit hole"));
        ResyncHandler resync = resyncHandler(books);
        resync.onResyncRequested(new IndexResyncRequested("pc5", "pc5-search-1"), IGNORED);

        resync.resyncPending();

        assertLines("task=resync book=- result=ok");
    }

    @Test
    void aFailedResyncIsAnErrorAndStillPropagates() {
        Datalake broken = new Datalake() {
            @Override
            public String store(Book book) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<String> locate(int bookId) {
                return Optional.empty();
            }

            @Override
            public Book read(String location, int bookId) throws IOException {
                throw new IOException("unreachable");
            }

            @Override
            public SortedMap<Integer, String> locations() throws IOException {
                throw new IOException("datalake down");
            }

            @Override
            public void checkAvailable() throws IOException {
                throw new IOException("datalake down");
            }
        };
        ResyncHandler resync = resyncHandler(broken);
        resync.onResyncRequested(new IndexResyncRequested("pc5", "pc5-search-1"), IGNORED);

        assertThrows(IOException.class, resync::resyncPending);

        assertLines("task=resync book=- result=error");
    }

    private ResyncHandler resyncHandler(Datalake datalake) {
        IndexBook resyncBook = new IndexBook(datalake, new Tokenizer());
        return new ResyncHandler(new ResyncIndex(datalake, resyncBook), new EventIndexWriter(IGNORED, "pc2"), IGNORED, 0, taskLog);
    }
}
