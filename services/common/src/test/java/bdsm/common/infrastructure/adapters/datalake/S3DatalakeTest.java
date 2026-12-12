package bdsm.common.infrastructure.adapters.datalake;

import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.ports.Datalake;
import bdsm.common.infrastructure.config.Config;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class S3DatalakeTest extends DatalakeContractTest {

    private static final String ENDPOINT = Config.get("DATALAKE_S3_TEST_ENDPOINT", "http://localhost:7070");
    private static final String ACCESS_KEY = Config.get("DATALAKE_S3_TEST_ACCESS_KEY", "stage3");
    private static final String SECRET_KEY = Config.get("DATALAKE_S3_TEST_SECRET_KEY", "stage3-secret");

    private final String bucket = "datalake-test-" + UUID.randomUUID().toString().substring(0, 8);
    private final List<S3Datalake> opened = new ArrayList<>();
    private S3Client client;

    @BeforeEach
    void createBucket() {
        client = S3Client.builder()
                .endpointOverride(URI.create(ENDPOINT))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY)))
                .httpClient(UrlConnectionHttpClient.builder().connectionTimeout(Duration.ofSeconds(1)).build())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .overrideConfiguration(configuration -> configuration.retryStrategy(builder -> builder.maxAttempts(1)))
                .build();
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
        opened.forEach(S3Datalake::close);
        for (S3Object object : client.listObjectsV2Paginator(request -> request.bucket(bucket)).contents()) {
            client.deleteObject(request -> request.bucket(bucket).key(object.key()));
        }
        client.deleteBucket(request -> request.bucket(bucket));
        client.close();
    }

    @Override
    protected Datalake open() throws Exception {
        S3Datalake datalake = new S3Datalake(ENDPOINT, bucket, ACCESS_KEY, SECRET_KEY);
        opened.add(datalake);
        return datalake;
    }

    @Test
    void storesHeaderBodyAndMarkerUnderTheLocation() throws Exception {
        String location = open().store(new Book(5, "Title: X", "body"));

        assertTrue(location.matches("\\d{8}/\\d{2}"), location);
        assertEquals("Title: X", object(location + "/5.header.txt"));
        assertEquals("body", object(location + "/5.body.txt"));
        assertEquals("", object("ids/5/" + location));
    }

    @Test
    void aHeaderAndBodyWithoutMarkerAreNotABook() throws Exception {
        put("20260101/00/4.header.txt", "h");
        put("20260101/00/4.body.txt", "b");
        Datalake datalake = open();

        assertTrue(datalake.locate(4).isEmpty());
        assertTrue(datalake.locations().isEmpty());
    }

    @Test
    void aBookIsNotConfusedWithAnotherWhoseIdStartsTheSame() throws Exception {
        Datalake datalake = open();
        datalake.store(new Book(110, "h", "b"));

        assertTrue(datalake.locate(11).isEmpty());
    }

    @Test
    void withTwoLocationsLocateAndLocationsReturnTheLatest() throws Exception {
        Datalake datalake = open();
        String stored = datalake.store(new Book(6, "h", "b"));
        put("20000101/00/6.header.txt", "old");
        put("20000101/00/6.body.txt", "old");
        put("ids/6/20000101/00", "");
        put("29991231/23/6.header.txt", "new");
        put("29991231/23/6.body.txt", "new");
        put("ids/6/29991231/23", "");

        assertEquals(Optional.of("29991231/23"), datalake.locate(6));
        assertEquals("29991231/23", datalake.locations().get(6));
        assertEquals(1, datalake.locations().size());
        assertTrue(stored.compareTo("29991231/23") < 0);
    }

    @Test
    void aBucketThatDoesNotExistGivesAClearError() {
        String missing = bucket + "-missing";

        IOException error = assertThrows(IOException.class, () -> new S3Datalake(ENDPOINT, missing, ACCESS_KEY, SECRET_KEY));

        assertTrue(error.getMessage().contains(missing), error.getMessage());
        assertTrue(error.getMessage().contains(ENDPOINT), error.getMessage());
    }

    @Test
    void readingAMissingObjectNamesItsKey() throws Exception {
        Datalake datalake = open();
        put("20260101/00/8.header.txt", "h");

        IOException error = assertThrows(IOException.class, () -> datalake.read("20260101/00", 8));

        assertTrue(error.getMessage().contains("20260101/00/8.body.txt"), error.getMessage());
    }

    @Test
    void aBucketDeletedAfterStartingMakesTheDatalakeNotReady() throws Exception {
        String other = bucket + "-gone";
        client.createBucket(request -> request.bucket(other));
        S3Datalake datalake = new S3Datalake(ENDPOINT, other, ACCESS_KEY, SECRET_KEY);
        opened.add(datalake);
        client.deleteBucket(request -> request.bucket(other));

        Readiness readiness = new DatalakeReadinessCheck(datalake).check();

        assertFalse(readiness.ready());
        assertTrue(readiness.reason().contains(other), readiness.reason());
    }

    private void put(String key, String content) {
        client.putObject(request -> request.bucket(bucket).key(key), RequestBody.fromString(content));
    }

    private String object(String key) {
        return client.getObjectAsBytes(request -> request.bucket(bucket).key(key)).asUtf8String();
    }
}
