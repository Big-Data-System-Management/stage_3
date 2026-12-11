package bdsm.automation.infrastructure.adapters.http;

import bdsm.automation.architecture.ports.ClusterProbe;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalLong;

public class HttpClusterProbe implements ClusterProbe {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @Override
    public OptionalLong readyBooks(String instanceUrl) {
        return number(instanceUrl + "/ready", "books");
    }

    @Override
    public OptionalLong storedBooks(String ingestionUrl) {
        return number(ingestionUrl + "/ingest/list", "count");
    }

    @Override
    public int bookStatus(String instanceUrl, int bookId) {
        return get(instanceUrl + "/books/" + bookId).map(HttpResponse::statusCode).orElse(0);
    }

    @Override
    public OptionalLong total(String instanceUrl, String query) {
        return number(instanceUrl + "/search?limit=1&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8), "total");
    }

    private OptionalLong number(String url, String field) {
        Optional<HttpResponse<String>> response = get(url);
        if (response.isEmpty()) return OptionalLong.empty();
        try {
            JsonObject body = Json.GSON.fromJson(response.get().body(), JsonObject.class);
            JsonElement value = body == null ? null : body.get(field);
            return value == null || !value.isJsonPrimitive() ? OptionalLong.empty() : OptionalLong.of(value.getAsLong());
        } catch (JsonParseException | NumberFormatException | IllegalStateException e) {
            return OptionalLong.empty();
        }
    }

    private Optional<HttpResponse<String>> get(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET().build();
            return Optional.of(client.send(request, HttpResponse.BodyHandlers.ofString()));
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
