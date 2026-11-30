package bdsm.search.readiness;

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
            return new Readiness(true, "ready", (int) published, null);
        } catch (MongoException e) {
            return new Readiness(false, "cannot read from MongoDB", 0, null);
        }
    }
}
