package bdsm.indexing.infrastructure.adapters.broker;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.indexing.architecture.ports.IndexWriter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

class InMemoryDatamart implements IndexWriter {

    final Map<Integer, BookMetadata> published = new TreeMap<>();
    final Map<Integer, String> locations = new TreeMap<>();
    final Map<Integer, Set<String>> terms = new TreeMap<>();
    final List<Integer> indexCalls = new ArrayList<>();

    @Override
    public boolean isPublished(int bookId) {
        return published.containsKey(bookId);
    }

    @Override
    public void index(BookMetadata metadata, String location, Set<String> bookTerms) {
        indexCalls.add(metadata.bookId());
        published.put(metadata.bookId(), metadata);
        locations.put(metadata.bookId(), location);
        terms.put(metadata.bookId(), bookTerms);
    }

    @Override
    public void rebuild(Loader loader) throws Exception {
        InMemoryDatamart staging = new InMemoryDatamart();
        loader.load(staging);
        published.clear();
        published.putAll(staging.published);
        locations.clear();
        locations.putAll(staging.locations);
        terms.clear();
        terms.putAll(staging.terms);
        indexCalls.addAll(staging.indexCalls);
    }
}
