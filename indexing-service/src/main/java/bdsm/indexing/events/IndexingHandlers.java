package bdsm.indexing.events;

import bdsm.common.events.BookDownloaded;
import bdsm.common.events.BookIndexed;
import bdsm.common.events.IndexRebuildRequested;
import bdsm.common.events.Publisher;
import bdsm.indexing.application.IndexBook;
import bdsm.indexing.application.IndexWriter;
import bdsm.indexing.application.RebuildIndex;
import bdsm.indexing.application.RebuildNotSupportedException;

import java.util.Locale;
import java.util.function.Function;

public class IndexingHandlers {

    private final IndexBook indexBook;
    private final RebuildIndex rebuildIndex;
    private final Function<Publisher, IndexWriter> writers;

    public IndexingHandlers(IndexBook indexBook, RebuildIndex rebuildIndex, Function<Publisher, IndexWriter> writers) {
        this.indexBook = indexBook;
        this.rebuildIndex = rebuildIndex;
        this.writers = writers;
    }

    public void onBookDownloaded(BookDownloaded event, Publisher publisher) throws Exception {
        int bookId = event.bookId();
        if (indexBook.execute(bookId, event.path(), writers.apply(publisher))) {
            System.out.printf("[Indexing] Book %d indexed%n", bookId);
        } else {
            System.out.printf("[Indexing] Book %d is already published%n", bookId);
        }
        publisher.publish(new BookIndexed(bookId));
    }

    public void onRebuildRequested(IndexRebuildRequested event, Publisher publisher) throws Exception {
        long start = System.nanoTime();
        int books;
        try {
            books = rebuildIndex.execute(writers.apply(publisher));
        } catch (RebuildNotSupportedException e) {
            System.out.println("[Indexing] Rebuild request ignored: " + e.getMessage());
            return;
        }
        System.out.printf(Locale.ROOT, "[Indexing] Index rebuilt from %d books in %.1f s%n", books, (System.nanoTime() - start) / 1e9);
    }
}
