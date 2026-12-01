package bdsm.indexing.application;

import bdsm.common.datalake.Datalake;
import bdsm.common.model.Book;
import bdsm.common.text.Tokenizer;
import bdsm.indexing.metadata.MetadataExtractor;

import java.io.IOException;
import java.util.HashSet;

public class IndexBook {

    private final Datalake books;
    private final Tokenizer tokenizer;

    public IndexBook(Datalake books, Tokenizer tokenizer) {
        this.books = books;
        this.tokenizer = tokenizer;
    }

    public boolean execute(int bookId, String location, IndexWriter index) throws IOException {
        if (index.isPublished(bookId)) return false;
        indexInto(index, bookId, location);
        return true;
    }

    void indexInto(IndexWriter index, int bookId, String location) throws IOException {
        Book book = books.read(location, bookId);
        index.index(MetadataExtractor.extract(book), location, new HashSet<>(tokenizer.tokenize(book.body())));
    }
}
