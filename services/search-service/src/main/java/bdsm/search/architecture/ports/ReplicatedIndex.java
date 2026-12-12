package bdsm.search.architecture.ports;

import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.search.architecture.model.IndexSnapshot;

public interface ReplicatedIndex {

    void apply(BookProcessed book);

    IndexSnapshot snapshot(String instance, long takenAt);

    void restore(IndexSnapshot snapshot);

    int size();

    Integer lastBook();
}
