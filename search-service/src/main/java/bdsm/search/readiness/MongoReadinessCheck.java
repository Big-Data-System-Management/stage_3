package bdsm.search.readiness;

import bdsm.common.readiness.Readiness;
import bdsm.common.readiness.ReadinessCheck;
import com.mongodb.MongoException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static com.mongodb.client.model.Filters.eq;

public class MongoReadinessCheck implements ReadinessCheck {

    private final MongoCollection<Document> books;

    public MongoReadinessCheck(MongoDatabase database, Duration timeout) {
        this.books = database.getCollection("books").withTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public Readiness check() {
        try {
            long published = books.countDocuments(eq("status", "published"));
            return Readiness.ok().with("books", published);
        } catch (MongoException e) {
            return Readiness.notReady("cannot read from MongoDB");
        }
    }

    @Override
    public String name() {
        return "MongoDB";
    }
}
