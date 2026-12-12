package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.Settings;
import bdsm.automation.architecture.ports.ClusterProbe;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestBooksTest {

    private static final Settings SETTINGS = new Settings(7900, "secret", "latest", "latest", 80, "auto", "auto", 0, 60000, "/ready", true, "/app/books");
    private static final ClusterPlan PLAN = new ClusterPlan(Design.REPLICATED, new Node("PC1", "10.0.0.1"),
            List.of(new Node("PC2", "10.0.0.2"), new Node("PC3", "10.0.0.3")), List.of(), List.of(), SETTINGS);

    @Test
    void requestsTheFirstBooksAndWaitsUntilEveryInstanceHasThem() throws Exception {
        FakeAgents agents = new FakeAgents();
        agents.ids = List.of(11, 12, 13, 14);
        List<Integer> requested = new ArrayList<>();
        MemoryResults results = new MemoryResults();
        RequestBooks books = new RequestBooks(agents, (host, ids, node) -> requested.addAll(ids), probe(3), results, line -> { });

        boolean complete = books.execute(PLAN, "replicated-books", 3, 2, Duration.ofMinutes(1));

        assertTrue(complete);
        assertEquals(List.of(11, 12, 13), requested);
        List<String> summary = results.files.get("replicated-books/replicated-books-books-summary.csv").lines().skip(1).toList();
        assertEquals(List.of("datalake", "PC2", "PC3"), summary.stream().map(line -> line.split(",")[5]).toList());
        assertTrue(summary.stream().allMatch(line -> line.split(",")[7].equals("3")));
    }

    @Test
    void stopsWhenTheBooksStopArriving() throws Exception {
        FakeAgents agents = new FakeAgents();
        agents.ids = List.of(11, 12, 13);
        MemoryResults results = new MemoryResults();
        RequestBooks books = new RequestBooks(agents, (host, ids, node) -> { }, probe(1), results, line -> { });

        assertFalse(books.execute(PLAN, "r", 0, 1, Duration.ofMillis(1)));
        assertTrue(results.files.get("r/r-books-summary.csv").contains("PC2,,1,"));
    }

    @Test
    void failsWithoutRequestingWhenAWorkerGivesNoBookCount() throws Exception {
        FakeAgents agents = new FakeAgents();
        agents.ids = List.of(11, 12, 13);
        List<Integer> requested = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        RequestBooks books = new RequestBooks(agents, (host, ids, node) -> requested.addAll(ids),
                probe(OptionalLong.of(0), OptionalLong.empty()), new MemoryResults(), lines::add);

        assertFalse(books.execute(PLAN, "r", 0, 2, Duration.ofMillis(1)));
        assertTrue(requested.isEmpty());
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("PC2 (http://10.0.0.2:7003/ready)"));
        assertTrue(lines.get(0).contains("PC3 (http://10.0.0.3:7003/ready)"));
    }

    private static ClusterProbe probe(long books) {
        return probe(OptionalLong.of(books), OptionalLong.of(books));
    }

    private static ClusterProbe probe(OptionalLong stored, OptionalLong ready) {
        return new ClusterProbe() {
            @Override
            public OptionalLong readyBooks(String instanceUrl) {
                return ready;
            }

            @Override
            public OptionalLong storedBooks(String ingestionUrl) {
                return stored;
            }

            @Override
            public int bookStatus(String instanceUrl, int bookId) {
                return 200;
            }

            @Override
            public OptionalLong total(String instanceUrl, String query) {
                return OptionalLong.of(1);
            }
        };
    }
}
