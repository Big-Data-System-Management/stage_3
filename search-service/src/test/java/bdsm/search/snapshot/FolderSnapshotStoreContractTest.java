package bdsm.search.snapshot;

import bdsm.search.replica.SnapshotStore;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

class FolderSnapshotStoreContractTest extends SnapshotStoreContractTest {

    @TempDir
    Path root;

    @Override
    protected SnapshotStore open() {
        return new FolderSnapshotStore(root.resolve("snapshots"));
    }

    @Override
    protected List<String> storedNames() throws Exception {
        try (Stream<Path> files = Files.list(root.resolve("snapshots"))) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }
}
