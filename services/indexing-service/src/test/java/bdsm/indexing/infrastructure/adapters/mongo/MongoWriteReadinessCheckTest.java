package bdsm.indexing.infrastructure.adapters.mongo;

import bdsm.common.architecture.model.Readiness;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class MongoWriteReadinessCheckTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    @Test
    void anInstanceIsReadyWhenItReachesThePrimary() {
        try (MongoClient client = MongoClients.create("mongodb://localhost:27017/?serverSelectionTimeoutMS=1000")) {
            assumeTrue(isAvailable(client), "MongoDB is not available, skipping the ready case");

            assertEquals(Readiness.ok(), new MongoWriteReadinessCheck(client.getDatabase("search_engine"), TIMEOUT).check());
        }
    }

    @Test
    void anUnreachableMongoDBMakesTheInstanceNotReadyWithinTheTimeout() {
        try (MongoClient client = MongoClients.create("mongodb://localhost:1/?serverSelectionTimeoutMS=30000")) {
            long start = System.nanoTime();

            Readiness readiness = new MongoWriteReadinessCheck(client.getDatabase("search_engine"), TIMEOUT).check();

            assertFalse(readiness.ready());
            assertEquals("cannot reach a writable MongoDB primary", readiness.reason());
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
