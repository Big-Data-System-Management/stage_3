package bdsm.indexing.architecture.ports;

import bdsm.common.architecture.model.BookMetadata;

import java.util.Set;

public interface IndexWriter {

    boolean isPublished(int bookId);

    void index(BookMetadata metadata, String location, Set<String> terms);

    void rebuild(Loader loader) throws Exception;

    interface Loader {
        void load(IndexWriter staging) throws Exception;
    }
}
