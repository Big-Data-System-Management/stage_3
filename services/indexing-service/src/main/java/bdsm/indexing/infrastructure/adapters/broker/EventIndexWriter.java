package bdsm.indexing.infrastructure.adapters.broker;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.common.architecture.ports.Publisher;
import bdsm.indexing.architecture.ports.IndexWriter;
import bdsm.indexing.architecture.ports.RebuildNotSupportedException;

import java.util.ArrayList;
import java.util.Set;

public class EventIndexWriter implements IndexWriter {

    private final Publisher publisher;
    private final String node;

    public EventIndexWriter(Publisher publisher, String node) {
        this.publisher = publisher;
        this.node = node;
    }

    @Override
    public boolean isPublished(int bookId) {
        return false;
    }

    @Override
    public void index(BookMetadata metadata, String location, Set<String> terms) {
        try {
            publisher.publish(new BookProcessed(metadata.bookId(), node, metadata, new ArrayList<>(terms)));
        } catch (Exception e) {
            throw new IllegalStateException("Book " + metadata.bookId() + " could not be published", e);
        }
    }

    @Override
    public void rebuild(Loader loader) {
        throw new RebuildNotSupportedException("the index rebuild is not supported with INDEX_BACKEND=memory");
    }
}
