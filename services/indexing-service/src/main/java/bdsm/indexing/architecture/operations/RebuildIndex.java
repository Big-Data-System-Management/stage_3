package bdsm.indexing.architecture.operations;

import bdsm.common.architecture.ports.Datalake;
import bdsm.indexing.architecture.ports.IndexWriter;

import java.util.Map;
import java.util.SortedMap;

public class RebuildIndex {

    private final Datalake books;
    private final IndexBook indexBook;

    public RebuildIndex(Datalake books, IndexBook indexBook) {
        this.books = books;
        this.indexBook = indexBook;
    }

    public int execute(IndexWriter index) throws Exception {
        SortedMap<Integer, String> stored = books.locations();
        index.rebuild(staging -> {
            for (Map.Entry<Integer, String> book : stored.entrySet()) indexBook.indexInto(staging, book.getKey(), book.getValue());
        });
        int caughtUp = 0;
        for (Map.Entry<Integer, String> book : books.locations().entrySet()) {
            if (index.isPublished(book.getKey())) continue;
            indexBook.indexInto(index, book.getKey(), book.getValue());
            caughtUp++;
        }
        return stored.size() + caughtUp;
    }
}
