package bdsm.search.infrastructure.adapters.mongo;

import bdsm.common.architecture.model.Readiness;
import bdsm.common.infrastructure.config.Config;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class MongoReadinessCheckTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    @Test
    void anInstanceIsReadyWhenItCanReadTheBooksAndReportsThePublishedOnes() {
        String uri = Config.get("MONGO_URI", "mongodb://localhost:27017");
        String separator = uri.contains("?") ? "&" : "/?";
        try (MongoClient client = MongoClients.create(uri + separator + "serverSelectionTimeoutMS=1000")) {
            assumeTrue(isAvailable(client), "MongoDB is not available, skipping the ready case");
            MongoDatabase database = client.getDatabase("search_engine_test_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                database.getCollection("books").insertMany(List.of(
                        new Document("_id", 11).append("status", "published"),
                        new Document("_id", 12).append("status", "published"),
                        new Document("_id", 13).append("status", "indexing")));

                assertEquals(Readiness.ok().with("books", 2L), new MongoReadinessCheck(database, TIMEOUT).check());
            } finally {
                database.drop();
            }
        }
    }

    @Test
    void anUnreachableMongoDBMakesTheInstanceNotReadyWithinTheTimeout() {
        try (MongoClient client = MongoClients.create("mongodb://localhost:1/?serverSelectionTimeoutMS=30000")) {
            long start = System.nanoTime();

            Readiness readiness = new MongoReadinessCheck(client.getDatabase("search_engine"), TIMEOUT).check();

            assertFalse(readiness.ready());
            assertEquals("cannot read from MongoDB", readiness.reason());
            assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(10)) < 0,
                    "the check must not wait for the 30 s server selection timeout");
        }
    }

    private static boolean isAvailable(MongoClient client) {
        try {
            client.getDatabase("admin").runCommand(new Document("ping", 1));
            return true;
        } catch (MongoException e) {
            return false;
        }
    }
}
