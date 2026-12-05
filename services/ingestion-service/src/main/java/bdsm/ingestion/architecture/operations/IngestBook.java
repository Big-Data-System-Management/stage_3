package bdsm.ingestion.architecture.operations;

import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.model.TaskResult;
import bdsm.common.architecture.ports.Datalake;
import bdsm.ingestion.architecture.domain.GutenbergSplitter;
import bdsm.ingestion.architecture.ports.BookSource;

import java.io.IOException;
import java.util.Optional;

public class IngestBook {

    private static final int LOCK_STRIPES = 32;

    public record Outcome(TaskResult result, Optional<String> location) {
    }

    private final Datalake datalake;
    private final BookSource source;
    private final Object[] locks = new Object[LOCK_STRIPES];

    public IngestBook(Datalake datalake, BookSource source) {
        this.datalake = datalake;
        this.source = source;
        for (int i = 0; i < LOCK_STRIPES; i++) locks[i] = new Object();
    }

    public Outcome execute(int bookId) throws IOException, InterruptedException {
        synchronized (locks[Math.floorMod(bookId, LOCK_STRIPES)]) {
            return ensureStored(bookId);
        }
    }

    private Outcome ensureStored(int bookId) throws IOException, InterruptedException {
        Optional<String> stored = datalake.locate(bookId);
        if (stored.isPresent()) {
            System.out.printf("[Ingestion] Book %d is already stored, skipping the download%n", bookId);
            return new Outcome(TaskResult.SKIPPED, stored);
        }
        return downloadBookAndEnsureStored(bookId);
    }

    private Outcome downloadBookAndEnsureStored(int bookId) throws IOException, InterruptedException {
        Optional<String> text = source.fetch(bookId);
        if (text.isEmpty()) {
            System.err.printf("[Ingestion] Book %d does not exist, it will not be retried%n", bookId);
            return new Outcome(TaskResult.MISSING, Optional.empty());
        }
        Optional<Book> book = GutenbergSplitter.split(bookId, text.get());
        if (book.isEmpty()) {
            System.err.printf("[Ingestion] Book %d has no Project Gutenberg markers, it will not be retried%n", bookId);
            return new Outcome(TaskResult.INVALID, Optional.empty());
        }
        Optional<String> stored = datalake.locate(bookId);
        if (stored.isPresent()) {
            System.out.printf("[Ingestion] Book %d was stored by another instance meanwhile%n", bookId);
            return new Outcome(TaskResult.SKIPPED, stored);
        }
        return new Outcome(TaskResult.OK, Optional.of(datalake.store(book.get())));
    }
}
