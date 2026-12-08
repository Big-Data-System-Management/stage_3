package bdsm.automation.infrastructure.adapters.http;

import bdsm.automation.architecture.domain.Images;
import bdsm.automation.architecture.model.ChaosOrder;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.LoadOrder;
import bdsm.automation.architecture.model.NodeOrder;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.operations.CheckNode;
import bdsm.automation.architecture.operations.DeployNode;
import bdsm.automation.architecture.operations.DescribeNode;
import bdsm.automation.architecture.operations.ReadBookIds;
import bdsm.automation.architecture.operations.RunChaosOnNode;
import bdsm.automation.architecture.operations.RunLoadOnNode;
import bdsm.automation.architecture.operations.StopNode;
import bdsm.automation.architecture.ports.Containers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

public class AgentServer {

    public static final String TOKEN_HEADER = "X-Agent-Token";

    private final int port;
    private final String token;
    private final DescribeNode describe;
    private final DeployNode deploy;
    private final StopNode stop;
    private final CheckNode check;
    private final Containers containers;
    private final RunLoadOnNode load;
    private final RunChaosOnNode chaos;
    private final ReadBookIds bookIds;
    private final Object lock = new Object();
    private HttpServer server;

    public AgentServer(int port, String token, DescribeNode describe, DeployNode deploy, StopNode stop, CheckNode check,
                       Containers containers, RunLoadOnNode load, RunChaosOnNode chaos, ReadBookIds bookIds) {
        if (token == null || token.isBlank()) throw new IllegalArgumentException("The agent needs a token");
        this.port = port;
        this.token = token;
        this.describe = describe;
        this.deploy = deploy;
        this.stop = stop;
        this.check = check;
        this.containers = containers;
        this.load = load;
        this.chaos = chaos;
        this.bookIds = bookIds;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newFixedThreadPool(8));
        route("GET", "/info", exchange -> json(exchange, 200, describe.execute()));
        route("POST", "/deploy", exchange -> {
            NodeOrder order = read(exchange, NodeOrder.class);
            CommandResult result;
            synchronized (lock) {
                result = deploy.execute(order);
            }
            json(exchange, 200, result);
        });
        route("POST", "/stop", exchange -> {
            StopRequest request = read(exchange, StopRequest.class);
            CommandResult result;
            synchronized (lock) {
                result = stop.execute(request.design(), request.role(), request.removeData());
            }
            json(exchange, 200, result);
        });
        route("GET", "/containers", exchange -> json(exchange, 200, containers.list("stage3-")));
        route("POST", "/containers/stop", exchange -> json(exchange, 200, containers.stop(read(exchange, ContainerRequest.class).names())));
        route("POST", "/containers/start", exchange -> json(exchange, 200, containers.start(read(exchange, ContainerRequest.class).names())));
        route("POST", "/check", exchange -> {
            CheckRequest request = read(exchange, CheckRequest.class);
            json(exchange, 200, check.execute(request.gateway(), request.gatewayPort(), request.peers()));
        });
        route("GET", "/logs", exchange -> {
            Map<String, String> query = query(exchange);
            String container = query.getOrDefault("container", "");
            if (!container.startsWith("stage3-")) {
                json(exchange, 400, Map.of("error", "only stage3 containers"));
                return;
            }
            text(exchange, 200, containers.logs(container, Integer.parseInt(query.getOrDefault("tail", "200"))));
        });
        route("GET", "/logs/all", exchange -> {
            String container = query(exchange).getOrDefault("container", "");
            if (!container.startsWith("stage3-")) {
                json(exchange, 400, Map.of("error", "only stage3 containers"));
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream output = exchange.getResponseBody()) {
                containers.allLogs(container, output);
            }
        });
        route("POST", "/load", exchange -> {
            LoadOrder order = read(exchange, LoadOrder.class);
            if (!Images.isProjectImage(order.image())) {
                json(exchange, 400, Map.of("error", "only project images"));
                return;
            }
            json(exchange, 200, load.execute(order));
        });
        route("POST", "/chaos", exchange -> {
            ChaosOrder order = read(exchange, ChaosOrder.class);
            if (order.containers().isEmpty() || !order.containers().stream().allMatch(name -> name.startsWith("stage3-"))) {
                json(exchange, 400, Map.of("error", "only stage3 containers"));
                return;
            }
            json(exchange, 200, chaos.execute(order));
        });
        route("GET", "/books/ids", exchange -> {
            String image = query(exchange).getOrDefault("image", "");
            if (!Images.isProjectImage(image)) {
                json(exchange, 400, Map.of("error", "only project images"));
                return;
            }
            json(exchange, 200, bookIds.execute(image));
        });
        server.start();
    }

    public void stop() {
        if (server != null) server.stop(0);
    }

    private void route(String method, String path, Handler handler) {
        server.createContext(path, exchange -> {
            try {
                if (!exchange.getRequestURI().getPath().equals(path)) {
                    json(exchange, 404, Map.of("error", "not found"));
                } else if (!authorized(exchange)) {
                    json(exchange, 401, Map.of("error", "missing or wrong " + TOKEN_HEADER));
                } else if (!exchange.getRequestMethod().equals(method)) {
                    json(exchange, 405, Map.of("error", "use " + method));
                } else {
                    handler.handle(exchange);
                }
            } catch (Exception e) {
                json(exchange, 500, Map.of("error", String.valueOf(e.getMessage())));
            } finally {
                exchange.close();
            }
        });
    }

    private boolean authorized(HttpExchange exchange) {
        String sent = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
        return sent != null && MessageDigest.isEqual(sent.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8));
    }

    private static <T> T read(HttpExchange exchange, Class<T> type) throws IOException {
        try (InputStream body = exchange.getRequestBody()) {
            return Json.GSON.fromJson(new String(body.readAllBytes(), StandardCharsets.UTF_8), type);
        }
    }

    private static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> values = new HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null) return values;
        for (String pair : raw.split("&")) {
            String[] parts = pair.split("=", 2);
            values.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8), parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        return values;
    }

    private static void json(HttpExchange exchange, int status, Object value) throws IOException {
        send(exchange, status, "application/json", Json.GSON.toJson(value));
    }

    private static void text(HttpExchange exchange, int status, String value) throws IOException {
        send(exchange, status, "text/plain; charset=utf-8", value);
    }

    private static void send(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    @FunctionalInterface
    private interface Handler {
        void handle(HttpExchange exchange) throws Exception;
    }

    record StopRequest(Design design, Role role, boolean removeData) {
    }

    record ContainerRequest(List<String> names) {
    }

    record CheckRequest(String gateway, int gatewayPort, List<String> peers) {
    }
}
