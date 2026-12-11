package bdsm.search.infrastructure.adapters.mongo;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.infrastructure.config.Config;
import bdsm.search.architecture.model.BookFilter;
import bdsm.search.architecture.ports.BookRepository;
import bdsm.search.architecture.ports.BookRepositoryContractTest;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.Updates;
import com.mongodb.event.CommandListener;
import com.mongodb.event.CommandStartedEvent;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.mongodb.client.model.Filters.eq;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class MongoBookRepositoryTest extends BookRepositoryContractTest {

    private static final List<String> COMMANDS = new CopyOnWriteArrayList<>();

    private static MongoClient client;
    private MongoDatabase database;
    private BookRepository repository;

    @BeforeAll
    static void connect() {
        String uri = Config.get("MONGO_URI", "mongodb://localhost:27017");
        String separator = uri.contains("?") ? "&" : "/?";
        client = MongoClients.create(MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(uri + separator + "serverSelectionTimeoutMS=1000"))
                .addCommandListener(new CommandListener() {
                    @Override
                    public void commandStarted(CommandStartedEvent event) {
                        COMMANDS.add(event.getCommandName());
                    }
                })
                .build());
        assumeTrue(isAvailable(), "MongoDB is not available, skipping MongoBookRepositoryTest");
    }

    @Test
    void findPublishedSendsASingleRequestToMongoDB() {
        COMMANDS.clear();

        repository.findPublished(Set.of(11, 12, 2000, 30), new BookFilter(null, "en", null), 1, 2);

        assertEquals(List.of("aggregate"), COMMANDS);
    }

    private static boolean isAvailable() {
        try {
            client.getDatabase("admin").runCommand(new Document("ping", 1));
            return true;
        } catch (MongoException e) {
            return false;
        }
    }

    @AfterAll
    static void disconnect() {
        if (client != null) client.close();
    }

    @AfterEach
    void dropDatabase() {
        if (database != null) database.drop();
    }

    @Override
    protected BookRepository createRepository() {
        database = client.getDatabase("search_engine_test_" + UUID.randomUUID().toString().replace("-", ""));
        repository = new MongoBookRepository(database);
        return repository;
    }

    @Override
    protected void store(BookMetadata book, boolean published, String... terms) {
        database.getCollection("books").insertOne(new Document("_id", book.bookId())
                .append("title", book.title())
                .append("author", book.author())
                .append("language", book.language())
                .append("year", book.year())
                .append("path", "datalake/20261029/10/" + book.bookId())
                .append("status", published ? "published" : "indexing")
                .append("indexed_at", new Date()));
        for (String term : terms) {
            database.getCollection("inverted_index").updateOne(eq("term", term),
                    Updates.addToSet("postings", book.bookId()), new UpdateOptions().upsert(true));
        }
    }
}
