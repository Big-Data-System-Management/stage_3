package bdsm.search.snapshot;

import bdsm.common.json.Json;
import bdsm.common.s3.S3Clients;
import bdsm.search.replica.SnapshotStore;
import bdsm.search.repository.IndexSnapshot;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.lang.ref.SoftReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public class S3SnapshotStore implements SnapshotStore, AutoCloseable {

    private static final Pattern FILE_NAME = Pattern.compile("index-(\\d{13})-(.+)\\.json\\.gz");
    private static final int BUFFER_BYTES = 1 << 16;

    private final S3Client client;
    private final String bucket;
    private final String prefix;
    private String loadedKey;
    private SoftReference<IndexSnapshot> loaded = new SoftReference<>(null);

    public S3SnapshotStore(S3Client client, String bucket, String prefix) {
        this.client = client;
        this.bucket = bucket;
        this.prefix = prefix;
    }

    public static S3SnapshotStore connect(String endpoint, String bucket, String accessKey, String secretKey, String prefix)
            throws IOException {
        S3Client client = S3Clients.create(endpoint, accessKey, secretKey);
        try {
            client.headBucket(request -> request.bucket(bucket));
        } catch (SdkException e) {
            client.close();
            throw new IOException("Cannot use bucket " + bucket + " at " + endpoint + " for the snapshots; check that it exists: "
                    + e.getMessage(), e);
        }
        return new S3SnapshotStore(client, bucket, prefix);
    }

    @Override
    public void save(IndexSnapshot snapshot) throws IOException {
        String instance = snapshot.instance().replaceAll("[^A-Za-z0-9_-]", "-");
        String key = prefix + String.format(Locale.ROOT, "index-%013d-%s.json.gz", snapshot.takenAt(), instance);
        Path temporary = Files.createTempFile("index-", ".json.gz");
        try {
            try (Writer writer = new BufferedWriter(new OutputStreamWriter(
                    new FastGzipOutputStream(Files.newOutputStream(temporary)), StandardCharsets.UTF_8), BUFFER_BYTES)) {
                Json.GSON.toJson(snapshot, writer);
            }
            client.putObject(request -> request.bucket(bucket).key(key), RequestBody.fromFile(temporary));
        } catch (SdkException e) {
            throw new IOException("Could not upload the snapshot " + key + " to bucket " + bucket + ": " + e.getMessage(), e);
        } finally {
            Files.deleteIfExists(temporary);
        }
        deleteOlderSnapshotsOf(instance, key);
    }

    @Override
    public synchronized Optional<IndexSnapshot> latest() throws IOException {
        Optional<String> newest = snapshotKeys().stream().max(Comparator.naturalOrder());
        if (newest.isEmpty()) return Optional.empty();
        String key = newest.get();
        IndexSnapshot cached = loaded.get();
        if (key.equals(loadedKey) && cached != null) return Optional.of(cached);
        IndexSnapshot snapshot = download(key);
        loadedKey = key;
        loaded = new SoftReference<>(snapshot);
        return Optional.of(snapshot);
    }

    @Override
    public void close() {
        client.close();
    }

    private IndexSnapshot download(String key) throws IOException {
        try (ResponseInputStream<GetObjectResponse> object = client.getObject(request -> request.bucket(bucket).key(key));
             Reader reader = new BufferedReader(new InputStreamReader(
                     new GZIPInputStream(object, BUFFER_BYTES), StandardCharsets.UTF_8), BUFFER_BYTES)) {
            return Json.GSON.fromJson(reader, IndexSnapshot.class);
        } catch (NoSuchKeyException e) {
            throw new IOException("The snapshot " + key + " was deleted from bucket " + bucket + " before it could be read", e);
        } catch (SdkException e) {
            throw new IOException("Could not download the snapshot " + key + " from bucket " + bucket + ": " + e.getMessage(), e);
        }
    }

    private void deleteOlderSnapshotsOf(String instance, String keep) throws IOException {
        for (String key : snapshotKeys()) {
            Matcher name = FILE_NAME.matcher(key.substring(prefix.length()));
            if (!name.matches() || !name.group(2).equals(instance) || key.equals(keep)) continue;
            try {
                client.deleteObject(request -> request.bucket(bucket).key(key));
            } catch (SdkException e) {
                System.err.println("[Search] Could not delete the old snapshot " + key + ": " + e.getMessage());
            }
        }
    }

    private List<String> snapshotKeys() throws IOException {
        try {
            return client.listObjectsV2Paginator(request -> request.bucket(bucket).prefix(prefix)).contents().stream()
                    .map(S3Object::key)
                    .filter(key -> FILE_NAME.matcher(key.substring(prefix.length())).matches())
                    .toList();
        } catch (SdkException e) {
            throw new IOException("Could not list the snapshots under " + prefix + " in bucket " + bucket + ": " + e.getMessage(), e);
        }
    }

    private static final class FastGzipOutputStream extends GZIPOutputStream {

        private FastGzipOutputStream(OutputStream out) throws IOException {
            super(out, BUFFER_BYTES);
            def.setLevel(Deflater.BEST_SPEED);
        }
    }
}
