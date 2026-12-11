package bdsm.ingestion.infrastructure.adapters.broker;

import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.model.events.BookRequested;
import bdsm.common.architecture.ports.Publisher;
import bdsm.common.infrastructure.adapters.datalake.TimeHierarchyDatalake;
import bdsm.common.infrastructure.log.TaskLog;
import bdsm.ingestion.architecture.operations.IngestBook;
import bdsm.ingestion.architecture.ports.BookSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IngestionHandlerTaskLogTest {

    private static final String TEXT = "Title: Pi\n\n*** START OF THE PROJECT GUTENBERG EBOOK PI ***\n\n3.14159\n\n*** END OF THE PROJECT GUTENBERG EBOOK PI ***\nlicense";
    private static final Publisher IGNORED = event -> {
    };

    @TempDir
    Path root;

    private final List<String> lines = new ArrayList<>();

    private IngestionHandler handlerWith(BookSource source) throws IOException {
        return new IngestionHandler(new IngestBook(new TimeHierarchyDatalake(root), source),
                new TaskLog("pc1", "pc1-ingestion-1", "ingestion", lines::add));
    }

    private void assertOneLine(int bookId, String result) {
        assertEquals(1, lines.size(), lines.toString());
        String expected = "node=pc1 instance=pc1-ingestion-1 role=ingestion task=download book=" + bookId + " result=" + result + " ms=\\d+";
        assertTrue(lines.get(0).matches(expected), lines.get(0));
    }

    @Test
    void aBookStoredNowIsOk() throws Exception {
        handlerWith(id -> Optional.of(TEXT)).handle(new BookRequested(5), IGNORED);

        assertOneLine(5, "ok");
    }

    @Test
    void aBookAlreadyStoredIsSkipped() throws Exception {
        new TimeHierarchyDatalake(root).store(new Book(5, "Title: Pi", "3.14159"));

        handlerWith(id -> Optional.of(TEXT)).handle(new BookRequested(5), IGNORED);

        assertOneLine(5, "skipped");
    }

    @Test
    void aBookStoredByAnotherInstanceDuringTheDownloadIsSkipped() throws Exception {
        handlerWith(id -> {
            new TimeHierarchyDatalake(root).store(new Book(id, "Title: Pi", "3.14159"));
            return Optional.of(TEXT);
        }).handle(new BookRequested(5), IGNORED);

        assertOneLine(5, "skipped");
    }

    @Test
    void aBookThatDoesNotExistIsMissing() throws Exception {
        handlerWith(id -> Optional.empty()).handle(new BookRequested(5), IGNORED);

        assertOneLine(5, "missing");
    }

    @Test
    void aBookWithoutGutenbergMarkersIsInvalid() throws Exception {
        handlerWith(id -> Optional.of("no markers at all")).handle(new BookRequested(5), IGNORED);

        assertOneLine(5, "invalid");
    }

    @Test
    void aFailureIsAnErrorAndStillPropagates() throws Exception {
        IngestionHandler handler = handlerWith(id -> {
            throw new IOException("mirror down");
        });

        IOException error = assertThrows(IOException.class, () -> handler.handle(new BookRequested(5), IGNORED));

        assertEquals("mirror down", error.getMessage());
        assertOneLine(5, "error");
    }

    @Test
    void aFailedPublicationIsAnError() throws Exception {
        IngestionHandler handler = handlerWith(id -> Optional.of(TEXT));

        assertThrows(IllegalStateException.class, () -> handler.handle(new BookRequested(5), event -> {
            throw new IllegalStateException("broker down");
        }));

        assertOneLine(5, "error");
    }
}
