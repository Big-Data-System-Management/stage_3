package bdsm.indexing.events;

import bdsm.common.events.IndexResyncCompleted;
import bdsm.common.events.IndexResyncRequested;
import bdsm.common.events.Publisher;
import bdsm.indexing.application.IndexWriter;
import bdsm.indexing.application.ResyncIndex;

import java.util.List;
import java.util.Locale;

public class ResyncHandler {

    private final ResyncIndex resyncIndex;
    private final IndexWriter writer;

    public ResyncHandler(ResyncIndex resyncIndex, IndexWriter writer) {
        this.resyncIndex = resyncIndex;
        this.writer = writer;
    }

    public void onResyncRequested(IndexResyncRequested event, Publisher publisher) throws Exception {
        String instance = event.instance();
        if (instance == null || instance.isBlank()) {
            System.err.println("[Indexing] Resync request without an instance ignored, sent by node " + event.node());
            return;
        }
        long start = System.nanoTime();
        ResyncIndex.Result result = resyncIndex.execute(writer);
        publisher.publish(new IndexResyncCompleted(List.of(instance)));
        if (!result.unreadable().isEmpty()) {
            System.err.printf("[Indexing] Resync for %s skipped %d books that could not be read: %s%n",
                    instance, result.unreadable().size(), result.unreadable());
        }
        System.out.printf(Locale.ROOT, "[Indexing] Resync for %s: %d books republished in %.1f s%n",
                instance, result.republished(), (System.nanoTime() - start) / 1e9);
    }
}
