package bdsm.ingestion;

import bdsm.common.config.Config;
import bdsm.common.datalake.Datalake;
import bdsm.common.datalake.TimeHierarchyDatalake;
import bdsm.common.events.BookRequested;
import bdsm.common.events.EventBus;
import bdsm.common.http.ServiceApp;
import bdsm.ingestion.api.IngestionController;
import bdsm.ingestion.events.IngestionHandler;
import bdsm.ingestion.source.BookSource;
import bdsm.ingestion.source.GutenbergSource;
import bdsm.ingestion.source.LocalSource;
import bdsm.ingestion.storage.BookLocator;
import bdsm.ingestion.storage.TimeHierarchyBookLocator;
import io.javalin.Javalin;

import java.nio.file.Path;

public class App {

    public static void main(String[] args) throws Exception {
        int port = Config.getInt("INGESTION_PORT", 7001);
        int threads = Config.getInt("INGESTION_HTTP_THREADS", 8);
        int workers = Config.getInt("INGESTION_WORKERS", 1);

        String source = Config.get("BOOK_SOURCE", "gutenberg");
        BookSource books = source.equals("gutenberg") ? new GutenbergSource() : new LocalSource(Path.of(source));

        Path datalakePath = Config.getPath("DATALAKE_PATH", "datalake");
        Datalake datalake = new TimeHierarchyDatalake(datalakePath);
        BookLocator locator = new TimeHierarchyBookLocator(datalakePath);

        EventBus events = EventBus.fromConfig();
        events.subscribe(BookRequested.class, "ingestion", workers, new IngestionHandler(datalake, locator, books));
        Runtime.getRuntime().addShutdownHook(new Thread(events::close));
        Javalin app = ServiceApp.create("ingestion-service", threads);
        new IngestionController(locator).register(app);
        app.start(port);
    }
}
