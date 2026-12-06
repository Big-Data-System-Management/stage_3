package bdsm.ingestion.infrastructure.adapters.broker;

import bdsm.common.architecture.model.TaskResult;
import bdsm.common.architecture.model.events.BookDownloaded;
import bdsm.common.architecture.model.events.BookRequested;
import bdsm.common.architecture.ports.EventHandler;
import bdsm.common.architecture.ports.Publisher;
import bdsm.common.infrastructure.log.TaskLog;
import bdsm.ingestion.architecture.operations.IngestBook;

public class IngestionHandler implements EventHandler<BookRequested> {

    private static final String TASK = "download";

    private final IngestBook ingestBook;
    private final TaskLog taskLog;

    public IngestionHandler(IngestBook ingestBook) {
        this(ingestBook, TaskLog.fromConfig("ingestion-service"));
    }

    public IngestionHandler(IngestBook ingestBook, TaskLog taskLog) {
        this.ingestBook = ingestBook;
        this.taskLog = taskLog;
    }

    @Override
    public void handle(BookRequested event, Publisher publisher) throws Exception {
        int bookId = event.bookId();
        long start = System.nanoTime();
        TaskResult result = TaskResult.ERROR;
        try {
            IngestBook.Outcome outcome = ingestBook.execute(bookId);
            if (outcome.location().isPresent()) notifyBookDownloaded(publisher, bookId, outcome.location().get());
            result = outcome.result();
        } finally {
            taskLog.record(TASK, bookId, result, start);
        }
    }

    private void notifyBookDownloaded(Publisher publisher, int bookId, String path) throws Exception {
        publisher.publish(new BookDownloaded(bookId, path));
        System.out.printf("[Ingestion] Book %d is available at %s%n", bookId, path);
    }
}
