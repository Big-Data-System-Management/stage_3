package bdsm.search;

import bdsm.search.snapshot.FolderSnapshotStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SnapshotBackendTest {

    private static final List<String> SETTINGS = List.of("SNAPSHOT_BACKEND", "DATALAKE_S3_ENDPOINT", "DATALAKE_S3_ACCESS_KEY",
            "DATALAKE_S3_SECRET_KEY");

    @AfterEach
    void clear() {
        SETTINGS.forEach(System::clearProperty);
    }

    @Test
    void theFolderIsTheDefault() throws Exception {
        System.setProperty("SNAPSHOT_BACKEND", "folder");

        assertInstanceOf(FolderSnapshotStore.class, App.snapshotStore(new ArrayList<>()));
    }

    @Test
    void anUnknownBackendIsRejected() {
        System.setProperty("SNAPSHOT_BACKEND", "ftp");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> App.snapshotStore(new ArrayList<>()));

        assertEquals("SNAPSHOT_BACKEND must be folder or s3, got: ftp", error.getMessage());
    }

    @Test
    void theS3BackendNeedsItsSettings() {
        System.setProperty("SNAPSHOT_BACKEND", "s3");
        System.setProperty("DATALAKE_S3_ENDPOINT", "http://localhost:7070");

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> App.snapshotStore(new ArrayList<>()));

        assertEquals("DATALAKE_S3_ACCESS_KEY is required when SNAPSHOT_BACKEND=s3", error.getMessage());
    }
}
