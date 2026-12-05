package bdsm.common.infrastructure.adapters.datalake;

import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.ports.Datalake;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;

import static bdsm.common.infrastructure.adapters.datalake.TimeHierarchyScanner.BODY_SUFFIX;
import static bdsm.common.infrastructure.adapters.datalake.TimeHierarchyScanner.HEADER_SUFFIX;

public class S3Datalake implements Datalake, AutoCloseable {

    private static final DateTimeFormatter LOCATION = DateTimeFormatter.ofPattern("yyyyMMdd/HH");
    private static final String MARKERS = "ids/";
    private static final Duration CONNECTION_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    private final S3Client client;
    private final String bucket;
    private final String endpoint;

    public S3Datalake(String endpoint, String bucket, String accessKey, String secretKey) throws IOException {
        this.bucket = bucket;
        this.endpoint = endpoint;
        this.client = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .httpClient(UrlConnectionHttpClient.builder()
                        .connectionTimeout(CONNECTION_TIMEOUT)
                        .socketTimeout(READ_TIMEOUT)
                        .build())
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .build();
        try {
            checkAvailable();
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    @Override
    public String store(Book book) throws IOException {
        String location = LocalDateTime.now().format(LOCATION);
        put(key(location, book.id(), HEADER_SUFFIX), book.header());
        put(key(location, book.id(), BODY_SUFFIX), book.body());
        put(marker(book.id()) + location, "");
        return location;
    }

    @Override
    public Optional<String> locate(int bookId) throws IOException {
        String prefix = marker(bookId);
        try {
            return client.listObjectsV2Paginator(request -> request.bucket(bucket).prefix(prefix)).contents().stream()
                    .map(object -> object.key().substring(prefix.length()))
                    .max(String::compareTo);
        } catch (SdkException e) {
            throw failure("Could not list " + prefix, e);
        }
    }

    @Override
    public Book read(String location, int bookId) throws IOException {
        return new Book(bookId, get(key(location, bookId, HEADER_SUFFIX)), get(key(location, bookId, BODY_SUFFIX)));
    }

    @Override
    public SortedMap<Integer, String> locations() throws IOException {
        SortedMap<Integer, String> locations = new TreeMap<>();
        ListObjectsV2Request request = ListObjectsV2Request.builder().bucket(bucket).prefix(MARKERS).build();
        try {
            for (ListObjectsV2Response page : client.listObjectsV2Paginator(request)) {
                for (S3Object object : page.contents()) addMarker(locations, object.key());
            }
        } catch (SdkException e) {
            throw failure("Could not list " + MARKERS, e);
        }
        return locations;
    }

    @Override
    public void checkAvailable() throws IOException {
        try {
            client.headBucket(request -> request.bucket(bucket));
        } catch (NoSuchBucketException e) {
            throw missingBucket();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) throw missingBucket();
            throw new IOException("Cannot access bucket " + bucket + " at " + endpoint + ": " + e.getMessage(), e);
        } catch (SdkException e) {
            throw new IOException("Cannot reach the S3 datalake at " + endpoint + " (bucket " + bucket + "): " + e.getMessage(), e);
        }
    }

    @Override
    public void close() {
        client.close();
    }

    private IOException missingBucket() {
        return new IOException("Bucket " + bucket + " does not exist at " + endpoint + "; create it before starting the service");
    }

    private static void addMarker(SortedMap<Integer, String> locations, String key) {
        String rest = key.substring(MARKERS.length());
        int slash = rest.indexOf('/');
        if (slash <= 0) return;
        int bookId;
        try {
            bookId = Integer.parseInt(rest.substring(0, slash));
        } catch (NumberFormatException e) {
            return;
        }
        String location = rest.substring(slash + 1);
        if (location.isEmpty()) return;
        locations.merge(bookId, location, (current, other) -> current.compareTo(other) >= 0 ? current : other);
    }

    private void put(String key, String content) throws IOException {
        try {
            client.putObject(request -> request.bucket(bucket).key(key), RequestBody.fromString(content, StandardCharsets.UTF_8));
        } catch (SdkException e) {
            throw failure("Could not write " + key, e);
        }
    }

    private String get(String key) throws IOException {
        try {
            return client.getObjectAsBytes(request -> request.bucket(bucket).key(key)).asString(StandardCharsets.UTF_8);
        } catch (NoSuchKeyException e) {
            throw new IOException("Object " + key + " does not exist in bucket " + bucket, e);
        } catch (SdkException e) {
            throw failure("Could not read " + key, e);
        }
    }

    private IOException failure(String action, SdkException e) {
        return new IOException(action + " in bucket " + bucket + ": " + e.getMessage(), e);
    }

    private static String key(String location, int bookId, String suffix) {
        return location + "/" + bookId + suffix;
    }

    private static String marker(int bookId) {
        return MARKERS + bookId + "/";
    }
}
