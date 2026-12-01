package bdsm.search.snapshot;

import bdsm.common.config.Config;
import bdsm.common.s3.S3Clients;
import bdsm.search.replica.SnapshotStore;
import bdsm.search.repository.IndexSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class S3SnapshotStoreTest extends SnapshotStoreContractTest {

    private static final String ENDPOINT = Config.get("DATALAKE_S3_TEST_ENDPOINT", "http://localhost:7070");
    private static final String ACCESS_KEY = Config.get("DATALAKE_S3_TEST_ACCESS_KEY", "stage3");
    private static final String SECRET_KEY = Config.get("DATALAKE_S3_TEST_SECRET_KEY", "stage3-secret");
    private static final String PREFIX = "snapshots/";

    private final String bucket = "snapshots-test-" + UUID.randomUUID().toString().substring(0, 8);
    private final List<S3SnapshotStore> opened = new ArrayList<>();
    private S3Client client;

    @BeforeEach
    void createBucket() {
        client = S3Clients.create(ENDPOINT, ACCESS_KEY, SECRET_KEY);
        try {
            client.listBuckets();
        } catch (SdkException e) {
            client.close();
            client = null;
            assumeTrue(false, "S3 is not running on " + ENDPOINT);
        }
        client.createBucket(request -> request.bucket(bucket));
    }

    @AfterEach
    void deleteBucket() {
        if (client == null) return;
        opened.forEach(S3SnapshotStore::close);
        for (S3Object object : client.listObjectsV2Paginator(request -> request.bucket(bucket)).contents()) {
            client.deleteObject(request -> request.bucket(bucket).key(object.key()));
        }
        client.deleteBucket(request -> request.bucket(bucket));
        client.close();
    }

    @Override
    protected S3SnapshotStore open() {
        S3SnapshotStore store = new S3SnapshotStore(S3Clients.create(ENDPOINT, ACCESS_KEY, SECRET_KEY), bucket, PREFIX);
        opened.add(store);
        return store;
    }

    @Override
    protected List<String> storedNames() {
        return client.listObjectsV2Paginator(request -> request.bucket(bucket).prefix(PREFIX)).contents().stream()
                .map(object -> object.key().substring(PREFIX.length()))
                .sorted()
                .toList();
    }

    @Test
    void theSameKeyIsNotDownloadedTwice() throws Exception {
        SnapshotStore writer = open();
        writer.save(snapshot("pc1-search-1", 1_000, ALICE));
        S3SnapshotStore reader = open();
        IndexSnapshot first = reader.latest().orElseThrow();
        client.putObject(request -> request.bucket(bucket).key(PREFIX + "index-0000000001000-pc1-search-1.json.gz"),
                RequestBody.fromString("not a snapshot"));

        IndexSnapshot second = reader.latest().orElseThrow();

        assertSame(first, second);
        assertEquals(List.of(ALICE), second.books());
    }

    @Test
    void aNewerKeyIsDownloaded() throws Exception {
        S3SnapshotStore store = open();
        store.save(snapshot("pc1-search-1", 1_000, ALICE));
        store.latest();

        open().save(snapshot("pc2-search-1", 2_000, MOBY));

        assertEquals(List.of(MOBY), store.latest().orElseThrow().books());
    }

    @Test
    void snapshotsLiveUnderTheirPrefixAndOtherKeysAreIgnored() throws Exception {
        client.putObject(request -> request.bucket(bucket).key("ids/11/20261201/10"), RequestBody.empty());
        client.putObject(request -> request.bucket(bucket).key(PREFIX + "notes.txt"), RequestBody.fromString("x"));

        open().save(snapshot("pc1-search-1", 1_000, ALICE));

        assertEquals("pc1-search-1", open().latest().orElseThrow().instance());
        assertTrue(client.headObject(request -> request.bucket(bucket).key("ids/11/20261201/10")).sdkHttpResponse().isSuccessful());
    }

    @Test
    void aMissingBucketGivesAClearError() {
        S3SnapshotStore store = new S3SnapshotStore(S3Clients.create(ENDPOINT, ACCESS_KEY, SECRET_KEY), bucket + "-missing", PREFIX);
        opened.add(store);

        IOException error = assertThrows(IOException.class, store::latest);

        assertTrue(error.getMessage().contains(bucket + "-missing"), error.getMessage());
    }
}
