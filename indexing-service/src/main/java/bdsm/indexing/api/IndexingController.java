package bdsm.indexing.api;

import bdsm.indexing.application.IndexStatus;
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
