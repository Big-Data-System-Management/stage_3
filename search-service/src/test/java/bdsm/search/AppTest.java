package bdsm.search;

import com.mongodb.ReadPreference;
import com.mongodb.client.MongoClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppTest {

    @Test
    void mongoClientKeepsTheReadPreferenceOfTheConnectionString() {
        String uri = "mongodb://localhost:27017/?readPreference=secondaryPreferred";

        try (MongoClient client = App.createMongoClient(uri)) {
            assertEquals(ReadPreference.secondaryPreferred(), client.getDatabase("search_engine").getReadPreference());
        }
    }
}
