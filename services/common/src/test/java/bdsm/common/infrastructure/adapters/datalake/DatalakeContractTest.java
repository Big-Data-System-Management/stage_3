package bdsm.common.infrastructure.adapters.datalake;

import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.ports.Datalake;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

abstract class DatalakeContractTest {

    protected abstract Datalake open() throws Exception;

    @Test
    void aStoredBookIsLocatedAtTheLocationThatStoreReturned() throws Exception {
        Datalake datalake = open();

        String location = datalake.store(new Book(5, "Title: X", "text"));

        assertEquals(Optional.of(location), datalake.locate(5));
        assertEquals(Optional.of(location), open().locate(5));
    }

    @Test
    void readReturnsTheStoredBook() throws Exception {
        Book book = new Book(7, "Title: Pi\nAuthor: Someone", "3.14159 with an accent: café");

        String location = open().store(book);

        assertEquals(book, open().read(location, 7));
    }

    @Test
    void anUnknownBookIsNotLocated() throws Exception {
        Datalake datalake = open();
        datalake.store(new Book(1, "h", "b"));

        assertTrue(datalake.locate(2).isEmpty());
        assertTrue(open().locate(2).isEmpty());
    }

    @Test
    void locationsIncludeBooksThatAnotherInstanceStoresLater() throws Exception {
        Datalake reader = open();
        assertTrue(reader.locations().isEmpty());

        String nine = open().store(new Book(9, "h", "b"));
        String three = open().store(new Book(3, "h", "b"));

        assertEquals(Map.of(3, three, 9, nine), reader.locations());
        assertEquals(3, reader.locations().firstKey());
    }

    @Test
    void readingABookThatDoesNotExistThrowsIOException() throws Exception {
        Datalake datalake = open();
        String location = datalake.store(new Book(1, "h", "b"));

        assertThrows(IOException.class, () -> datalake.read(location, 2));
        assertThrows(IOException.class, () -> datalake.read("20260101/00", 1));
    }

    @Test
    void aWorkingDatalakeIsAvailableAndReady() throws Exception {
        Datalake datalake = open();

        datalake.checkAvailable();
        assertEquals(Readiness.ok(), new DatalakeReadinessCheck(datalake).check());
    }
}
