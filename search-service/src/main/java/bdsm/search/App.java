package bdsm.search;

import bdsm.common.config.Config;
import bdsm.common.events.EventBus;
import bdsm.common.http.ServiceApp;
import bdsm.common.readiness.BrokerReadinessCheck;
import bdsm.common.readiness.ReadinessCheck;
import bdsm.common.text.Tokenizer;
import bdsm.search.api.Cors;
import bdsm.search.api.SearchController;
import bdsm.search.events.IndexUpdates;
import bdsm.search.query.SearchService;
import bdsm.search.readiness.MongoReadinessCheck;
import bdsm.search.replica.IndexReplica;
import bdsm.search.replica.LocalResync;
import bdsm.search.replica.ReplicaTicker;
import bdsm.search.replica.SnapshotStore;
import bdsm.search.snapshot.FolderSnapshotStore;
import bdsm.search.snapshot.S3SnapshotStore;
import bdsm.search.repository.BookRepository;
import bdsm.search.repository.InMemoryIndex;
import bdsm.search.repository.MongoBookRepository;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import io.javalin.Javalin;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public class App {

    private static final Duration MONGO_CHECK_TIMEOUT = Duration.ofMillis(1500);

    public static void main(String[] args) throws Exception {
        int port = Config.getInt("SEARCH_PORT", 7003);
        int threads = Config.getInt("SEARCH_HTTP_THREADS", 32);
        String corsOrigin = Config.get("SEARCH_CORS_ORIGIN", "*");
        String backend = Config.get("INDEX_BACKEND", "mongo");

        List<AutoCloseable> resources = new ArrayList<>();
        List<ReadinessCheck> checks = new ArrayList<>();
        BookRepository repository = switch (backend) {
            case "mongo" -> mongoRepository(resources, checks);
            case "memory" -> memoryIndex(resources, checks);
            default -> throw new IllegalArgumentException("INDEX_BACKEND must be mongo or memory, got: " + backend);
        };
        Javalin app = createServer(new SearchService(repository, new Tokenizer()), threads, corsOrigin, checks);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            app.stop();
            resources.forEach(App::closeQuietly);
        }));
        app.start(port);
    }

    static MongoClient createMongoClient(String uri) {
        return MongoClients.create(uri);
    }

    public static Javalin createServer(SearchService service, int threads, String corsOrigin) {
        return createServer(service, threads, corsOrigin, List.of());
    }

    public static Javalin createServer(SearchService service, int threads, String corsOrigin, List<ReadinessCheck> checks) {
        Javalin app = ServiceApp.create("search-service", threads, checks);
        Cors.enable(app, corsOrigin);
        new SearchController(service).register(app);
        return app;
    }

    private static BookRepository mongoRepository(List<AutoCloseable> resources, List<ReadinessCheck> checks) {
        MongoClient client = createMongoClient(Config.get("MONGO_URI", "mongodb://localhost:27017"));
        resources.add(client);
        MongoDatabase database = client.getDatabase(Config.get("MONGO_DATABASE", "search_engine"));
        checks.add(new MongoReadinessCheck(database, MONGO_CHECK_TIMEOUT));
        return new MongoBookRepository(database);
    }

    private static BookRepository memoryIndex(List<AutoCloseable> resources, List<ReadinessCheck> checks) throws Exception {
        String instanceId = IndexUpdates.requireInstanceId(Config.get("INSTANCE_ID", null));
        InMemoryIndex index = new InMemoryIndex();
        EventBus events = EventBus.fromConfig();
        resources.add(events);
        LocalResync resync = new LocalResync();
        IndexReplica replica = new IndexReplica(index,
                snapshotStore(resources),
                IndexUpdates.queueMonitor(events, instanceId), resync, System::currentTimeMillis,
                new IndexReplica.Settings(instanceId,
                        Config.getInt("SNAPSHOT_INTERVAL_BOOKS", 500),
                        Config.getInt("SNAPSHOT_MAX_AGE_MS", 30_000),
                        Config.getInt("SNAPSHOT_CLOCK_MARGIN_MS", 2_000),
                        Config.getInt("SNAPSHOT_WAIT_MS", 60_000),
                        Config.getInt("RESYNC_TIMEOUT_MS", 120_000)));
        IndexUpdates.subscribe(events, instanceId, replica);
        checks.add(new BrokerReadinessCheck(events::isConnected));
        checks.add(replica);
        ReplicaTicker ticker = new ReplicaTicker(() -> {
            replica.tick();
            resync.completeIfRequested(replica);
        }, Config.getInt("REPLICA_TICK_MS", 1_000));
        resources.add(0, ticker);
        ticker.start();
        return index;
    }

    static SnapshotStore snapshotStore(List<AutoCloseable> resources) throws IOException {
        String backend = Config.get("SNAPSHOT_BACKEND", "folder");
        switch (backend) {
            case "folder" -> {
                return new FolderSnapshotStore(Config.getPath("SNAPSHOT_DIR", "snapshots"));
            }
            case "s3" -> {
                String endpoint = required("DATALAKE_S3_ENDPOINT");
                String bucket = Config.get("DATALAKE_S3_BUCKET", "datalake");
                String prefix = Config.get("SNAPSHOT_PREFIX", "snapshots/");
                S3SnapshotStore store = S3SnapshotStore.connect(endpoint, bucket,
                        required("DATALAKE_S3_ACCESS_KEY"), required("DATALAKE_S3_SECRET_KEY"), prefix);
                resources.add(store);
                System.out.println("[Search] Snapshots in bucket " + bucket + " under " + prefix + " at " + endpoint);
                return store;
            }
            default -> throw new IllegalArgumentException("SNAPSHOT_BACKEND must be folder or s3, got: " + backend);
        }
    }

    private static String required(String setting) {
        String value = Config.get(setting, null);
        if (value == null) throw new IllegalStateException(setting + " is required when SNAPSHOT_BACKEND=s3");
        return value;
    }

    private static void closeQuietly(AutoCloseable resource) {
        try {
            resource.close();
        } catch (Exception e) {
            System.err.println("[Search] Error closing " + resource.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
