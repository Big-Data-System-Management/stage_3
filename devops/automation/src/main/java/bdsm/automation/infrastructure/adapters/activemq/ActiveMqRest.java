package bdsm.automation.infrastructure.adapters.activemq;

import bdsm.automation.architecture.ports.BookRequests;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

public class ActiveMqRest implements BookRequests {

    private static final int PORT = 8161;
    private static final String CREDENTIALS = "admin:admin";
    private static final String TOPIC = "VirtualTopic.BookRequested";

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Override
    public void request(String brokerHost, List<Integer> bookIds, String node) {
        URI uri = URI.create("http://" + brokerHost + ":" + PORT + "/api/message/" + TOPIC + "?type=topic");
        String authorization = "Basic " + Base64.getEncoder().encodeToString(CREDENTIALS.getBytes(StandardCharsets.US_ASCII));
        for (int bookId : bookIds) {
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                    .header("Authorization", authorization)
                    .header("Origin", "http://" + brokerHost)
                    .header("Content-Type", "text/plain")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"book_id\":" + bookId + ",\"node\":\"" + node + "\"}"))
                    .build();
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    throw new IllegalStateException("The broker at " + brokerHost + " answered " + response.statusCode() + " for book " + bookId);
                }
            } catch (IOException e) {
                throw new IllegalStateException("No answer from the broker at " + brokerHost + ":" + PORT, e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted", e);
            }
        }
    }
}
