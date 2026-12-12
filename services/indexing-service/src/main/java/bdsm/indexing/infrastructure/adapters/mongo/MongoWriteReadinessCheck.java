package bdsm.indexing.infrastructure.adapters.mongo;

import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.ports.ReadinessCheck;
import com.mongodb.MongoException;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

public class MongoWriteReadinessCheck implements ReadinessCheck {

    private final MongoDatabase database;

    public MongoWriteReadinessCheck(MongoDatabase database, Duration timeout) {
        this.database = database.withTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public Readiness check() {
        try {
            database.runCommand(new Document("ping", 1));
            return Readiness.ok();
        } catch (MongoException e) {
            return Readiness.notReady("cannot reach a writable MongoDB primary");
        }
    }

    @Override
    public String name() {
        return "MongoDB";
    }
}
