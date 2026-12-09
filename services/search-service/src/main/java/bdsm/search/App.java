package bdsm.search;

import bdsm.common.architecture.domain.Tokenizer;
import bdsm.common.architecture.ports.ReadinessCheck;
import bdsm.common.infrastructure.adapters.broker.BrokerReadinessCheck;
import bdsm.common.infrastructure.adapters.broker.EventBus;
import bdsm.common.infrastructure.adapters.http.ServiceApp;
import bdsm.common.infrastructure.config.Config;
import bdsm.common.infrastructure.process.Startup;
import bdsm.search.architecture.domain.IndexReplica;
import bdsm.search.architecture.operations.SearchService;
import bdsm.search.architecture.ports.BookRepository;
import bdsm.search.infrastructure.adapters.broker.IndexUpdates;
import bdsm.search.infrastructure.adapters.filesystem.FolderSnapshotStore;
import bdsm.search.infrastructure.adapters.http.Cors;
import bdsm.search.infrastructure.adapters.http.SearchController;
import bdsm.search.infrastructure.adapters.memory.InMemoryIndex;
import bdsm.search.infrastructure.adapters.mongo.MongoBookRepository;
import bdsm.search.infrastructure.adapters.mongo.MongoReadinessCheck;
import bdsm.search.infrastructure.adapters.scheduler.ReplicaTicker;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import io.javalin.Javalin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public class App {

    private static final Duration MONGO_CHECK_TIMEOUT = Duration.ofMillis(1500);

    public static void main(String[] args) {
        Startup.run("Search", () -> start(args));
    }

    private static void start(String[] args) throws Exception {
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
        IndexReplica replica = new IndexReplica(index,
                new FolderSnapshotStore(Config.getPath("SNAPSHOT_DIR", "snapshots")),
                IndexUpdates.queueMonitor(events, instanceId), IndexUpdates.resyncRequester(events),
                System::currentTimeMillis,
                new IndexReplica.Settings(instanceId,
                        Config.getInt("SNAPSHOT_INTERVAL_BOOKS", 500),
                        Config.getInt("SNAPSHOT_MAX_AGE_MS", 30_000),
                        Config.getInt("SNAPSHOT_CLOCK_MARGIN_MS", 2_000),
                        Config.getInt("SNAPSHOT_WAIT_MS", 60_000),
                        Config.getInt("RESYNC_TIMEOUT_MS", 120_000)));
        IndexUpdates.subscribe(events, instanceId, replica);
        checks.add(new BrokerReadinessCheck(events::isConnected));
        checks.add(replica);
        ReplicaTicker ticker = new ReplicaTicker(replica::tick, Config.getInt("REPLICA_TICK_MS", 1_000));
        resources.add(0, ticker);
        ticker.start();
        return index;
    }

    private static void closeQuietly(AutoCloseable resource) {
        try {
            resource.close();
        } catch (Exception e) {
            System.err.println("[Search] Error closing " + resource.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
