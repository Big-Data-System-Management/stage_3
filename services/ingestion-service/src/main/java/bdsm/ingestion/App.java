package bdsm.ingestion;

import bdsm.common.architecture.model.events.BookRequested;
import bdsm.common.architecture.ports.Datalake;
import bdsm.common.infrastructure.adapters.broker.BrokerReadinessCheck;
import bdsm.common.infrastructure.adapters.broker.EventBus;
import bdsm.common.infrastructure.adapters.datalake.DatalakeReadinessCheck;
import bdsm.common.infrastructure.adapters.datalake.Datalakes;
import bdsm.common.infrastructure.adapters.http.ServiceApp;
import bdsm.common.infrastructure.config.Config;
import bdsm.common.infrastructure.process.Startup;
import bdsm.ingestion.architecture.operations.IngestBook;
import bdsm.ingestion.architecture.ports.BookSource;
import bdsm.ingestion.infrastructure.adapters.broker.IngestionHandler;
import bdsm.ingestion.infrastructure.adapters.filesystem.LocalSource;
import bdsm.ingestion.infrastructure.adapters.gutenberg.GutenbergSource;
import bdsm.ingestion.infrastructure.adapters.http.IngestionController;
import io.javalin.Javalin;

import java.nio.file.Path;
import java.util.List;

public class App {

    public static void main(String[] args) {
        Startup.run("Ingestion", () -> start(args));
    }

    private static void start(String[] args) throws Exception {
        int port = Config.getInt("INGESTION_PORT", 7001);
        int threads = Config.getInt("INGESTION_HTTP_THREADS", 8);
        int workers = Config.getInt("INGESTION_WORKERS", 1);

        String source = Config.get("BOOK_SOURCE", "gutenberg");
        BookSource books = source.equals("gutenberg") ? new GutenbergSource() : new LocalSource(Path.of(source));

        Datalake datalake = Datalakes.fromConfig();

        EventBus events = EventBus.fromConfig();
        events.subscribe(BookRequested.class, "ingestion", workers, new IngestionHandler(new IngestBook(datalake, books)));
        Runtime.getRuntime().addShutdownHook(new Thread(events::close));
        Javalin app = ServiceApp.create("ingestion-service", threads,
                List.of(new BrokerReadinessCheck(events::isConnected), new DatalakeReadinessCheck(datalake)));
        new IngestionController(datalake).register(app);
        app.start(port);
    }
}
