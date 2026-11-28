package bdsm.indexing.application;

import bdsm.common.model.Book;

import java.io.IOException;
import java.util.SortedMap;

public interface BookStore {

    Book read(String location, int bookId) throws IOException;

    SortedMap<Integer, String> locations() throws IOException;
}
