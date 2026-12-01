package bdsm.search;

import bdsm.common.config.Config;
import bdsm.common.events.EventBus;
import bdsm.common.http.ServiceApp;
import bdsm.common.text.Tokenizer;
import bdsm.search.api.Cors;
import bdsm.search.api.SearchController;
import bdsm.search.events.IndexUpdates;
import bdsm.search.query.SearchService;
import bdsm.search.replica.IndexReplica;
import bdsm.search.replica.LocalResync;
import bdsm.search.replica.ReplicaTicker;
import bdsm.search.snapshot.FolderSnapshotStore;
import bdsm.search.repository.BookRepository;
import bdsm.search.repository.InMemoryIndex;
import bdsm.search.repository.MongoBookRepository;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import io.javalin.Javalin;

import java.util.ArrayList;
import java.util.List;

public class App {

    public static void main(String[] args) throws Exception {
        int port = Config.getInt("SEARCH_PORT", 7003);
        int threads = Config.getInt("SEARCH_HTTP_THREADS", 32);
        String corsOrigin = Config.get("SEARCH_CORS_ORIGIN", "*");
        String backend = Config.get("INDEX_BACKEND", "mongo");

        List<AutoCloseable> resources = new ArrayList<>();
        BookRepository repository = switch (backend) {
            case "mongo" -> mongoRepository(resources);
            case "memory" -> memoryIndex(resources);
            default -> throw new IllegalArgumentException("INDEX_BACKEND must be mongo or memory, got: " + backend);
        };
        Javalin app = createServer(new SearchService(repository, new Tokenizer()), threads, corsOrigin);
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
        Javalin app = ServiceApp.create("search-service", threads);
        Cors.enable(app, corsOrigin);
        new SearchController(service).register(app);
        return app;
    }

    private static BookRepository mongoRepository(List<AutoCloseable> resources) {
        MongoClient client = createMongoClient(Config.get("MONGO_URI", "mongodb://localhost:27017"));
        resources.add(client);
        return new MongoBookRepository(client.getDatabase(Config.get("MONGO_DATABASE", "search_engine")));
    }

    private static BookRepository memoryIndex(List<AutoCloseable> resources) throws Exception {
        String instanceId = IndexUpdates.requireInstanceId(Config.get("INSTANCE_ID", null));
        InMemoryIndex index = new InMemoryIndex();
        EventBus events = EventBus.fromConfig();
        resources.add(events);
        LocalResync resync = new LocalResync();
        IndexReplica replica = new IndexReplica(index,
                new FolderSnapshotStore(Config.getPath("SNAPSHOT_DIR", "snapshots")),
                IndexUpdates.queueMonitor(events, instanceId), resync, System::currentTimeMillis,
                new IndexReplica.Settings(instanceId,
                        Config.getInt("SNAPSHOT_INTERVAL_BOOKS", 500),
                        Config.getInt("SNAPSHOT_MAX_AGE_MS", 30_000),
                        Config.getInt("SNAPSHOT_CLOCK_MARGIN_MS", 2_000),
                        Config.getInt("SNAPSHOT_WAIT_MS", 60_000),
                        Config.getInt("RESYNC_TIMEOUT_MS", 120_000)));
        IndexUpdates.subscribe(events, instanceId, replica);
        ReplicaTicker ticker = new ReplicaTicker(() -> {
            replica.tick();
            resync.completeIfRequested(replica);
        }, Config.getInt("REPLICA_TICK_MS", 1_000));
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
