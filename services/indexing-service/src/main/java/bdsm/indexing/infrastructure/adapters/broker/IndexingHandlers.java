package bdsm.indexing.infrastructure.adapters.broker;

import bdsm.common.architecture.model.TaskResult;
import bdsm.common.architecture.model.events.BookDownloaded;
import bdsm.common.architecture.model.events.BookIndexed;
import bdsm.common.architecture.model.events.IndexRebuildRequested;
import bdsm.common.architecture.ports.Publisher;
import bdsm.common.infrastructure.log.TaskLog;
import bdsm.indexing.architecture.operations.IndexBook;
import bdsm.indexing.architecture.operations.RebuildIndex;
import bdsm.indexing.architecture.ports.IndexWriter;
import bdsm.indexing.architecture.ports.RebuildNotSupportedException;

import java.util.Locale;
import java.util.function.Function;

public class IndexingHandlers {

    private final IndexBook indexBook;
    private final RebuildIndex rebuildIndex;
    private final Function<Publisher, IndexWriter> writers;
    private final TaskLog taskLog;

    public IndexingHandlers(IndexBook indexBook, RebuildIndex rebuildIndex, Function<Publisher, IndexWriter> writers) {
        this(indexBook, rebuildIndex, writers, TaskLog.fromConfig("indexing-service"));
    }

    public IndexingHandlers(IndexBook indexBook, RebuildIndex rebuildIndex, Function<Publisher, IndexWriter> writers, TaskLog taskLog) {
        this.indexBook = indexBook;
        this.rebuildIndex = rebuildIndex;
        this.writers = writers;
        this.taskLog = taskLog;
    }

    public void onBookDownloaded(BookDownloaded event, Publisher publisher) throws Exception {
        int bookId = event.bookId();
        long start = System.nanoTime();
        TaskResult result = TaskResult.ERROR;
        try {
            boolean indexed = indexBook.execute(bookId, event.path(), writers.apply(publisher));
            if (indexed) {
                System.out.printf("[Indexing] Book %d indexed%n", bookId);
            } else {
                System.out.printf("[Indexing] Book %d is already published%n", bookId);
            }
            publisher.publish(new BookIndexed(bookId));
            result = indexed ? TaskResult.OK : TaskResult.SKIPPED;
        } finally {
            taskLog.record("index", bookId, result, start);
        }
    }

    public void onRebuildRequested(IndexRebuildRequested event, Publisher publisher) throws Exception {
        long start = System.nanoTime();
        TaskResult result = TaskResult.ERROR;
        int books;
        try {
            books = rebuildIndex.execute(writers.apply(publisher));
            result = TaskResult.OK;
        } catch (RebuildNotSupportedException e) {
            result = TaskResult.SKIPPED;
            System.out.println("[Indexing] Rebuild request ignored: " + e.getMessage());
            return;
        } finally {
            taskLog.record("rebuild", null, result, start);
        }
        System.out.printf(Locale.ROOT, "[Indexing] Index rebuilt from %d books in %.1f s%n", books, (System.nanoTime() - start) / 1e9);
    }
}
