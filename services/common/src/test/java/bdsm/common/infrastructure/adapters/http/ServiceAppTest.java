package bdsm.common.infrastructure.adapters.http;

import bdsm.common.architecture.model.Readiness;
import bdsm.common.architecture.ports.ReadinessCheck;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServiceAppTest {

    private static final Duration TIMEOUT = Duration.ofMillis(300);

    private final HttpClient http = HttpClient.newHttpClient();
    private final CountDownLatch release = new CountDownLatch(1);
    private Javalin app;

    @AfterEach
    void stop() {
        release.countDown();
        if (app != null) app.stop();
    }

    private void start(List<ReadinessCheck> checks) {
        app = ServiceApp.create("ingestion-service", 8, checks, "pc1", "ingestion", TIMEOUT).start(0);
    }

    private HttpResponse<String> get(String path) throws Exception {
        URI uri = URI.create("http://localhost:" + app.port() + path);
        return http.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonObject json(HttpResponse<String> response) {
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    @Test
    void readyIs200WhenEveryCheckPassesAndCarriesTheirData() throws Exception {
        start(List.of(() -> Readiness.ok().with("books", 3), () -> Readiness.ok().with("last_book", 11)));

        HttpResponse<String> response = get("/ready");

        assertEquals(200, response.statusCode());
        JsonObject body = json(response);
        assertEquals("pc1", body.get("node").getAsString());
        assertEquals("ingestion", body.get("role").getAsString());
        assertTrue(body.get("ready").getAsBoolean());
        assertEquals("ready", body.get("reason").getAsString());
        assertEquals(3, body.get("books").getAsInt());
        assertEquals(11, body.get("last_book").getAsInt());
    }

    @Test
    void readyIs200WithoutChecks() throws Exception {
        start(List.of());

        assertEquals(200, get("/ready").statusCode());
    }

    @Test
    void readyIs503WithTheReasonOfTheFirstCheckThatFailsAndSkipsTheRest() throws Exception {
        AtomicInteger later = new AtomicInteger();
        start(List.of(
                Readiness::ok,
                () -> Readiness.notReady("broker not connected"),
                () -> {
                    later.incrementAndGet();
                    return Readiness.notReady("datalake not available");
                }));

        HttpResponse<String> response = get("/ready");

        assertEquals(503, response.statusCode());
        assertFalse(json(response).get("ready").getAsBoolean());
        assertEquals("broker not connected", json(response).get("reason").getAsString());
        assertEquals(0, later.get());
    }

    @Test
    void aCheckThatThrowsMakesTheServiceNotReady() throws Exception {
        start(List.of(() -> {
            throw new IllegalStateException("boom");
        }));

        HttpResponse<String> response = get("/ready");

        assertEquals(503, response.statusCode());
        assertTrue(json(response).get("reason").getAsString().endsWith("check failed: boom"));
    }

    @Test
    void aCheckThatHangsFailsAfterTheTimeoutWithoutHoldingTheRequest() throws Exception {
        ReadinessCheck hanging = new ReadinessCheck() {
            @Override
            public Readiness check() {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return Readiness.ok();
            }

            @Override
            public String name() {
                return "datalake";
            }
        };
        start(List.of(hanging));

        for (int attempt = 0; attempt < 2; attempt++) {
            long started = System.nanoTime();
            HttpResponse<String> response = get("/ready");
            Duration took = Duration.ofNanos(System.nanoTime() - started);

            assertEquals(503, response.statusCode());
            assertEquals("datalake check did not answer in 300 ms", json(response).get("reason").getAsString());
            assertTrue(took.compareTo(TIMEOUT.plusMillis(700)) < 0, "took " + took.toMillis() + " ms");
        }
    }

    @Test
    void everyResponseCarriesTheNode() throws Exception {
        start(List.of(() -> Readiness.notReady("not yet")));
        app.get("/fails", ctx -> {
            throw new IllegalArgumentException("bad");
        });

        for (String path : List.of("/status", "/ready", "/missing", "/fails")) {
            assertEquals("pc1", get(path).headers().firstValue("X-Node").orElse(null), path);
        }
    }

    @Test
    void statusIsUnchanged() throws Exception {
        start(List.of(() -> Readiness.notReady("not yet")));

        HttpResponse<String> response = get("/status");

        assertEquals(200, response.statusCode());
        assertEquals(JsonParser.parseString("{\"service\":\"ingestion-service\",\"status\":\"running\"}"), json(response));
    }

    @Test
    void theRoleIsTheServiceNameWithoutTheSuffixUnlessROLEIsSet() throws Exception {
        app = ServiceApp.create("indexing-service", 8, List.of()).start(0);
        String expected = System.getenv("ROLE") == null ? "indexing" : System.getenv("ROLE");

        assertEquals(expected, json(get("/ready")).get("role").getAsString());
    }
}
