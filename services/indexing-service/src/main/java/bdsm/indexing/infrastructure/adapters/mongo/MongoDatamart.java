package bdsm.indexing.infrastructure.adapters.mongo;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.ports.ReadinessCheck;
import bdsm.indexing.architecture.model.IndexStats;
import bdsm.indexing.architecture.ports.IndexStatus;
import bdsm.indexing.architecture.ports.IndexWriter;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.BulkWriteOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.RenameCollectionOptions;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.UpdateOneModel;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.Updates;
import org.bson.Document;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Set;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;

public class MongoDatamart implements IndexWriter, IndexStatus, AutoCloseable {

    public static final String INDEX_COLLECTION = "inverted_index";
    public static final String BOOKS_COLLECTION = "books";
    public static final String INDEXING = "indexing";
    public static final String PUBLISHED = "published";
    private static final String STAGING_SUFFIX = "_rebuild";
    private static final double BYTES_PER_MB = 1024.0 * 1024.0;

    private final MongoClient client;
    private final MongoDatabase database;
    private final MongoCollection<Document> index;
    private final MongoCollection<Document> books;

    public MongoDatamart(String connectionUri, String databaseName) {
        this(MongoClients.create(connectionUri), databaseName, "");
    }

    private MongoDatamart(MongoClient client, String databaseName, String suffix) {
        this.client = client;
        this.database = client.getDatabase(databaseName);
        this.index = database.getCollection(INDEX_COLLECTION + suffix);
        this.books = database.getCollection(BOOKS_COLLECTION + suffix);
        createIndexes();
    }

    @Override
    public boolean isPublished(int bookId) {
        return books.find(and(eq("_id", bookId), eq("status", PUBLISHED))).first() != null;
    }

    @Override
    public void index(BookMetadata metadata, String location, Set<String> terms) {
        int bookId = metadata.bookId();
        books.updateOne(eq("_id", bookId), Updates.combine(
                Updates.set("title", metadata.title()),
                Updates.set("author", metadata.author()),
                Updates.set("language", metadata.language()),
                Updates.set("year", metadata.year()),
                Updates.set("path", location),
                Updates.setOnInsert("status", INDEXING)), new UpdateOptions().upsert(true));
        addPostings(bookId, terms);
        books.updateOne(eq("_id", bookId), Updates.combine(
                Updates.set("status", PUBLISHED),
                Updates.set("indexed_at", new Date())));
    }

    @Override
    public void rebuild(Loader loader) throws Exception {
        MongoDatamart staging = new MongoDatamart(client, database.getName(), STAGING_SUFFIX);
        staging.index.drop();
        staging.books.drop();
        staging.createIndexes();
        loader.load(staging);
        RenameCollectionOptions replace = new RenameCollectionOptions().dropTarget(true);
        staging.index.renameCollection(index.getNamespace(), replace);
        staging.books.renameCollection(books.getNamespace(), replace);
    }

    @Override
    public IndexStats stats() {
        long booksIndexed = books.countDocuments(eq("status", PUBLISHED));
        Document latest = books.find(eq("status", PUBLISHED)).sort(Sorts.descending("indexed_at")).first();
        String lastUpdate = latest == null ? null : latest.getDate("indexed_at").toInstant().toString();
        return new IndexStats(booksIndexed, lastUpdate, dataBytes(index) / BYTES_PER_MB);
    }

    public ReadinessCheck readinessCheck(Duration timeout) {
        return new MongoWriteReadinessCheck(database, timeout);
    }

    @Override
    public void close() {
        client.close();
    }

    private void addPostings(int bookId, Set<String> terms) {
        if (terms.isEmpty()) return;
        List<UpdateOneModel<Document>> updates = terms.stream()
                .map(term -> new UpdateOneModel<Document>(
                        eq("term", term),
                        Updates.addToSet("postings", bookId),
                        new UpdateOptions().upsert(true)))
                .toList();
        index.bulkWrite(updates, new BulkWriteOptions().ordered(false));
    }

    private void createIndexes() {
        index.createIndex(Indexes.ascending("term"), new IndexOptions().unique(true));
        books.createIndex(Indexes.ascending("status"));
    }

    private static long dataBytes(MongoCollection<Document> collection) {
        Document stats = collection.aggregate(List.of(
                new Document("$collStats", new Document("storageStats", new Document())))).first();
        if (stats == null) return 0;
        return ((Number) stats.get("storageStats", Document.class).get("size")).longValue();
    }
}
