package bdsm.automation.infrastructure.adapters.http;

import bdsm.automation.architecture.model.ChaosOrder;
import bdsm.automation.architecture.model.ChaosOutcome;
import bdsm.automation.architecture.model.Check;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.ContainerState;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.LoadOrder;
import bdsm.automation.architecture.model.LoadOutcome;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.NodeInfo;
import bdsm.automation.architecture.model.NodeOrder;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.ports.Agents;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;

public class AgentHttpClient implements Agents {

    private static final Duration QUICK = Duration.ofSeconds(60);
    private static final Duration SLOW = Duration.ofMinutes(30);

    private final int port;
    private final String token;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public AgentHttpClient(int port, String token) {
        this.port = port;
        this.token = token;
    }

    @Override
    public NodeInfo info(Node node) {
        return Json.GSON.fromJson(get(node, "/info", QUICK), NodeInfo.class);
    }

    @Override
    public CommandResult deploy(Node node, NodeOrder order) {
        return Json.GSON.fromJson(post(node, "/deploy", order, SLOW), CommandResult.class);
    }

    @Override
    public CommandResult stop(Node node, Design design, Role role, boolean removeData) {
        return Json.GSON.fromJson(post(node, "/stop", new AgentServer.StopRequest(design, role, removeData), SLOW), CommandResult.class);
    }

    @Override
    public CommandResult stopContainers(Node node, List<String> containers) {
        return Json.GSON.fromJson(post(node, "/containers/stop", new AgentServer.ContainerRequest(containers), SLOW), CommandResult.class);
    }

    @Override
    public CommandResult startContainers(Node node, List<String> containers) {
        return Json.GSON.fromJson(post(node, "/containers/start", new AgentServer.ContainerRequest(containers), SLOW), CommandResult.class);
    }

    @Override
    public List<ContainerState> containers(Node node) {
        return Json.GSON.fromJson(get(node, "/containers", QUICK), new TypeToken<List<ContainerState>>() { }.getType());
    }

    @Override
    public List<Check> check(Node node, String gatewayAddress, int gatewayPort, List<String> peers) {
        return Json.GSON.fromJson(post(node, "/check", new AgentServer.CheckRequest(gatewayAddress, gatewayPort, peers), SLOW),
                new TypeToken<List<Check>>() { }.getType());
    }

    @Override
    public String logs(Node node, String container, int tail) {
        return get(node, "/logs?container=" + URLEncoder.encode(container, StandardCharsets.UTF_8) + "&tail=" + tail, QUICK);
    }

    @Override
    public void allLogs(Node node, String container, Path file) {
        HttpRequest request = HttpRequest.newBuilder(uri(node, "/logs/all?container=" + URLEncoder.encode(container, StandardCharsets.UTF_8)))
                .timeout(SLOW).header(AgentServer.TOKEN_HEADER, token).GET().build();
        try {
            HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(file,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING));
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Agent of " + node.name() + " answered " + response.statusCode() + ": " + Files.readString(file));
            }
        } catch (IOException e) {
            throw new IllegalStateException("No answer from the agent of " + node.name() + " at " + node.address() + ":" + port
                    + " (" + e.getClass().getSimpleName() + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
    }

    @Override
    public LoadOutcome load(Node node, LoadOrder order) {
        return Json.GSON.fromJson(post(node, "/load", order, SLOW), LoadOutcome.class);
    }

    @Override
    public ChaosOutcome chaos(Node node, ChaosOrder order) {
        return Json.GSON.fromJson(post(node, "/chaos", order, SLOW), ChaosOutcome.class);
    }

    @Override
    public List<Integer> bookIds(Node node, String booksImage) {
        return Json.GSON.fromJson(get(node, "/books/ids?image=" + URLEncoder.encode(booksImage, StandardCharsets.UTF_8), SLOW),
                new TypeToken<List<Integer>>() { }.getType());
    }

    private String get(Node node, String path, Duration timeout) {
        return send(node, HttpRequest.newBuilder(uri(node, path)).timeout(timeout).GET());
    }

    private String post(Node node, String path, Object body, Duration timeout) {
        return send(node, HttpRequest.newBuilder(uri(node, path)).timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.GSON.toJson(body))));
    }

    private String send(Node node, HttpRequest.Builder builder) {
        try {
            HttpResponse<String> response = client.send(builder.header(AgentServer.TOKEN_HEADER, token).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Agent of " + node.name() + " answered " + response.statusCode() + ": " + response.body());
            }
            return response.body();
        } catch (IOException e) {
            throw new IllegalStateException("No answer from the agent of " + node.name() + " at " + node.address() + ":" + port
                    + " (" + e.getClass().getSimpleName() + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
    }

    private URI uri(Node node, String path) {
        return URI.create("http://" + node.address() + ":" + port + path);
    }
}
