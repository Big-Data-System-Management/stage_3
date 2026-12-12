package bdsm.common.infrastructure.adapters.datalake;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DatalakesTest {

    @TempDir
    Path root;

    @Test
    void theLocalBackendIsTheDefault() throws Exception {
        assertInstanceOf(TimeHierarchyDatalake.class, Datalakes.create(Map.<String, String>of()::get, root));
        assertInstanceOf(TimeHierarchyDatalake.class, Datalakes.create(Map.of("DATALAKE_BACKEND", "local")::get, root));
    }

    @Test
    void anUnknownBackendIsRejected() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> Datalakes.create(Map.of("DATALAKE_BACKEND", "ftp")::get, root));

        assertEquals("DATALAKE_BACKEND must be local or s3, got: ftp", error.getMessage());
    }

    @Test
    void theS3BackendNeedsItsSettings() {
        Map<String, String> settings = Map.of(
                "DATALAKE_BACKEND", "s3",
                "DATALAKE_S3_ENDPOINT", "http://localhost:7070",
                "DATALAKE_S3_ACCESS_KEY", "stage3");

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> Datalakes.create(settings::get, root));

        assertEquals("DATALAKE_S3_SECRET_KEY is required when DATALAKE_BACKEND=s3", error.getMessage());
    }
}
