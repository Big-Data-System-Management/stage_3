package bdsm.indexing.application;

import bdsm.common.datalake.Datalake;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ResyncIndex {

    public record Result(int republished, List<Integer> unreadable) {
    }

    private final Datalake books;
    private final IndexBook indexBook;

    public ResyncIndex(Datalake books, IndexBook indexBook) {
        this.books = books;
        this.indexBook = indexBook;
    }

    public Result execute(IndexWriter index) throws IOException {
        int republished = 0;
        List<Integer> unreadable = new ArrayList<>();
        for (Map.Entry<Integer, String> book : books.locations().entrySet()) {
            try {
                indexBook.indexInto(index, book.getKey(), book.getValue());
                republished++;
            } catch (IOException e) {
                unreadable.add(book.getKey());
            }
        }
        return new Result(republished, List.copyOf(unreadable));
    }
}
