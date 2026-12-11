package bdsm.indexing.infrastructure.adapters.http;

import bdsm.indexing.architecture.ports.IndexStatus;
import io.javalin.Javalin;

public class IndexingController {

    private final IndexStatus status;

    public IndexingController(IndexStatus status) {
        this.status = status;
    }

    public void register(Javalin app) {
        app.get("/index/status", ctx -> ctx.json(status.stats()));
    }
}
