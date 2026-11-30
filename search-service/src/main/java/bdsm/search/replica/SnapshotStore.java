package bdsm.search.replica;

import bdsm.search.repository.IndexSnapshot;

import java.io.IOException;
import java.util.Optional;

public interface SnapshotStore {

    void save(IndexSnapshot snapshot) throws IOException;

    Optional<IndexSnapshot> latest() throws IOException;
}
