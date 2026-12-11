package bdsm.indexing;

import bdsm.common.architecture.domain.Tokenizer;
import bdsm.common.architecture.model.events.BookDownloaded;
import bdsm.common.architecture.model.events.IndexRebuildRequested;
import bdsm.common.architecture.model.events.IndexResyncRequested;
import bdsm.common.architecture.ports.Datalake;
import bdsm.common.architecture.ports.Publisher;
import bdsm.common.architecture.ports.ReadinessCheck;
import bdsm.common.infrastructure.adapters.broker.BrokerReadinessCheck;
import bdsm.common.infrastructure.adapters.broker.EventBus;
import bdsm.common.infrastructure.adapters.datalake.DatalakeReadinessCheck;
import bdsm.common.infrastructure.adapters.datalake.Datalakes;
import bdsm.common.infrastructure.adapters.http.ApiError;
import bdsm.common.infrastructure.adapters.http.ServiceApp;
import bdsm.common.infrastructure.config.Config;
import bdsm.common.infrastructure.process.Startup;
import bdsm.indexing.architecture.operations.IndexBook;
import bdsm.indexing.architecture.operations.RebuildIndex;
import bdsm.indexing.architecture.operations.ResyncIndex;
import bdsm.indexing.architecture.ports.IndexWriter;
import bdsm.indexing.infrastructure.adapters.broker.EventIndexWriter;
import bdsm.indexing.infrastructure.adapters.broker.IndexingHandlers;
import bdsm.indexing.infrastructure.adapters.broker.ResyncHandler;
import bdsm.indexing.infrastructure.adapters.http.IndexingController;
import bdsm.indexing.infrastructure.adapters.mongo.MongoDatamart;
import io.javalin.Javalin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public class App {

    private static final Duration MONGO_CHECK_TIMEOUT = Duration.ofMillis(1500);

    public static void main(String[] args) {
        Startup.run("Indexing", () -> start(args));
    }

    private static void start(String[] args) throws Exception {
        int port = Config.getInt("INDEXING_PORT", 7002);
        int threads = Config.getInt("INDEXING_HTTP_THREADS", 8);
        int workers = Config.getInt("INDEXING_WORKERS", 2);
        String backend = Config.get("INDEX_BACKEND", "mongo");
        Datalake books = Datalakes.fromConfig();
        IndexBook indexBook = new IndexBook(books, new Tokenizer());
        RebuildIndex rebuildIndex = new RebuildIndex(books, indexBook);

        EventBus events = EventBus.fromConfig();
        List<AutoCloseable> resources = new ArrayList<>(List.of(events));
        List<ReadinessCheck> checks = new ArrayList<>(
                List.of(new BrokerReadinessCheck(events::isConnected), new DatalakeReadinessCheck(books)));
        MongoDatamart datamart = switch (backend) {
            case "mongo" -> openDatamart(resources, checks);
            case "memory" -> null;
            default -> throw new IllegalArgumentException("INDEX_BACKEND must be mongo or memory, got: " + backend);
        };
        Javalin app = ServiceApp.create("indexing-service", threads, checks);
        Function<Publisher, IndexWriter> writers = datamart == null ? eventWriters(app) : mongoWriters(app, datamart);

        IndexingHandlers handlers = new IndexingHandlers(indexBook, rebuildIndex, writers);
        events.subscribe(BookDownloaded.class, "indexing", workers, handlers::onBookDownloaded);
        events.subscribe(IndexRebuildRequested.class, "indexing", 1, handlers::onRebuildRequested);
        if (backend.equals("memory")) {
            ResyncHandler resync = new ResyncHandler(new ResyncIndex(books, indexBook),
                    new EventIndexWriter(events, Config.nodeId()), events, Config.getInt("RESYNC_GATHER_MS", 5_000));
            resources.add(0, resync);
            events.subscribe(IndexResyncRequested.class, "indexing", 1, resync::onResyncRequested);
            resync.start();
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> resources.forEach(App::closeQuietly)));
        app.start(port);
    }

    private static MongoDatamart openDatamart(List<AutoCloseable> resources, List<ReadinessCheck> checks) {
        MongoDatamart datamart = new MongoDatamart(
                Config.get("MONGO_URI", "mongodb://localhost:27017"),
                Config.get("MONGO_DATABASE", "search_engine"));
        resources.add(datamart);
        checks.add(datamart.readinessCheck(MONGO_CHECK_TIMEOUT));
        return datamart;
    }

    private static Function<Publisher, IndexWriter> mongoWriters(Javalin app, MongoDatamart datamart) {
        new IndexingController(datamart).register(app);
        return publisher -> datamart;
    }

    private static Function<Publisher, IndexWriter> eventWriters(Javalin app) {
        String node = Config.nodeId();
        app.get("/index/status", ctx -> ctx.status(501).json(new ApiError("not_implemented",
                "With INDEX_BACKEND=memory the index lives in the search instances; ask them instead")));
        return publisher -> new EventIndexWriter(publisher, node);
    }

    private static void closeQuietly(AutoCloseable resource) {
        try {
            resource.close();
        } catch (Exception e) {
            System.err.println("[Indexing] Error closing " + resource.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
