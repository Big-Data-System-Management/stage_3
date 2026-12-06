package bdsm.common.architecture.ports;

import bdsm.common.architecture.model.Book;

import java.io.IOException;
import java.util.Optional;
import java.util.SortedMap;

public interface Datalake {

    String store(Book book) throws IOException;

    Optional<String> locate(int bookId) throws IOException;

    Book read(String location, int bookId) throws IOException;

    SortedMap<Integer, String> locations() throws IOException;

    void checkAvailable() throws IOException;
}