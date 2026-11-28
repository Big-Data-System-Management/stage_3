package bdsm.indexing.datalake;

import bdsm.common.datalake.TimeHierarchyDatalake;
import bdsm.common.model.Book;
import bdsm.indexing.application.BookStore;

import java.io.IOException;
import java.nio.file.Path;
import java.util.SortedMap;
import java.util.TreeMap;

public class LocalBookStore implements BookStore {

    private final TimeHierarchyDatalake datalake;

    public LocalBookStore(TimeHierarchyDatalake datalake) {
        this.datalake = datalake;
    }

    @Override
    public Book read(String location, int bookId) throws IOException {
        return TimeHierarchyDatalake.readFrom(datalake.root().resolve(location), bookId);
    }

    @Override
    public SortedMap<Integer, String> locations() throws IOException {
        datalake.scan();
        SortedMap<Integer, String> locations = new TreeMap<>();
        for (int bookId : datalake.bookIds()) locations.put(bookId, relative(datalake.directory(bookId).orElseThrow()));
        return locations;
    }

    private String relative(Path directory) {
        return datalake.root().relativize(directory).toString().replace('\\', '/');
    }
}
