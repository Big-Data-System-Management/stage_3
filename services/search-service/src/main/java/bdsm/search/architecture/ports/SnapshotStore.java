package bdsm.search.architecture.ports;

import bdsm.search.architecture.model.IndexSnapshot;

import java.io.IOException;
import java.util.Optional;

public interface SnapshotStore {

    void save(IndexSnapshot snapshot) throws IOException;

    Optional<IndexSnapshot> latest() throws IOException;
}
