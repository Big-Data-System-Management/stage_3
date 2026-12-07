package bdsm.ingestion.infrastructure.adapters.gutenberg;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GutenbergSourceTest {

    private static final String BOOK = "*** START OF THE PROJECT GUTENBERG EBOOK X ***\ntext\n";

    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private HttpServer server;
    private String urlPattern;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setExecutor(threads);
        server.createContext("/1/pg1.txt", exchange -> {
            byte[] body = BOOK.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.createContext("/2/pg2.txt", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.createContext("/3/pg3.txt", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write("half of the book".getBytes(StandardCharsets.UTF_8));
                out.flush();
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        urlPattern = "http://localhost:" + server.getAddress().getPort() + "/%d/pg%d.txt";
    }

    @AfterEach
    void stopServer() {
        release.countDown();
        server.stop(0);
        threads.shutdownNow();
    }

    @Test
    void returnsTheTextOfTheBook() throws Exception {
        GutenbergSource source = new GutenbergSource(urlPattern, Duration.ofSeconds(10));

        assertEquals(Optional.of(BOOK), source.fetch(1));
    }

    @Test
    void aBookThatDoesNotExistIsEmpty() throws Exception {
        GutenbergSource source = new GutenbergSource(urlPattern, Duration.ofSeconds(10));

        assertTrue(source.fetch(2).isEmpty());
    }

    @Test
    void failsWhenTheWholeBookDoesNotArriveInTime() {
        GutenbergSource source = new GutenbergSource(urlPattern, Duration.ofMillis(500));
        long started = System.nanoTime();

        assertThrows(HttpTimeoutException.class, () -> source.fetch(3));

        assertTrue(Duration.ofNanos(System.nanoTime() - started).toSeconds() < 5);
    }
}
