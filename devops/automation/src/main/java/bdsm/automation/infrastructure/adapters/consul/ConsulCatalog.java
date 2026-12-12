package bdsm.automation.infrastructure.adapters.consul;

import bdsm.automation.architecture.model.CatalogEntry;
import bdsm.automation.architecture.ports.ServiceCatalog;
import bdsm.automation.infrastructure.adapters.http.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public class ConsulCatalog implements ServiceCatalog {

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @Override
    public List<CatalogEntry> entries(String consulAddress, String service) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + consulAddress + "/v1/health/service/" + service))
                    .timeout(Duration.ofSeconds(5)).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException("Consul answered " + response.statusCode());
            List<CatalogEntry> entries = new ArrayList<>();
            for (JsonElement element : Json.GSON.fromJson(response.body(), JsonArray.class)) {
                JsonObject item = element.getAsJsonObject();
                JsonObject registered = item.getAsJsonObject("Service");
                boolean passing = true;
                for (JsonElement check : item.getAsJsonArray("Checks")) {
                    passing &= "passing".equals(check.getAsJsonObject().get("Status").getAsString());
                }
                JsonObject meta = registered.has("Meta") && registered.get("Meta").isJsonObject() ? registered.getAsJsonObject("Meta") : new JsonObject();
                entries.add(new CatalogEntry(service, registered.get("ID").getAsString(),
                        meta.has("node") ? meta.get("node").getAsString() : "", registered.get("Address").getAsString(),
                        registered.get("Port").getAsInt(), passing));
            }
            return entries;
        } catch (IOException e) {
            throw new IllegalStateException("No answer from Consul at " + consulAddress, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
    }
}
