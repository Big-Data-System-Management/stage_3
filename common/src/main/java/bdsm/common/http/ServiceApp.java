package bdsm.common.http;

import bdsm.common.config.Config;
import bdsm.common.readiness.Readiness;
import bdsm.common.readiness.ReadinessCheck;
import io.javalin.Javalin;
import io.javalin.http.Context;
import org.eclipse.jetty.util.thread.QueuedThreadPool;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ServiceApp {

    private static final String SERVICE_SUFFIX = "-service";

    private ServiceApp() {
    }

    public static Javalin create(String serviceName, int maxThreads) {
        return create(serviceName, maxThreads, List.of());
    }

    public static Javalin create(String serviceName, int maxThreads, List<ReadinessCheck> checks) {
        return create(serviceName, maxThreads, checks, Config.nodeId(), Config.get("ROLE", role(serviceName)),
                Duration.ofMillis(Config.getInt("READY_CHECK_TIMEOUT_MS", 1500)));
    }

    static Javalin create(String serviceName, int maxThreads, List<ReadinessCheck> checks, String node, String role, Duration checkTimeout) {
        Javalin app = Javalin.create(config -> {
            config.jsonMapper(new GsonMapper());
            config.showJavalinBanner = false;
            config.jetty.threadPool = new QueuedThreadPool(maxThreads);
        });
        ReadinessProbe probe = new ReadinessProbe(checks, checkTimeout);
        app.before(ctx -> ctx.header("X-Node", node));
        app.get("/status", ctx -> ctx.json(Map.of("service", serviceName, "status", "running")));
        app.get("/ready", ctx -> ready(ctx, probe.run(), node, role));
        app.exception(IllegalArgumentException.class,
                (e, ctx) -> ctx.status(400).json(new ApiError("bad_request", e.getMessage())));
        return app;
    }

    public static void notImplemented(Context ctx) {
        ctx.status(501).json(new ApiError("not_implemented", ctx.method() + " " + ctx.path() + " is not implemented yet"));
    }

    private static void ready(Context ctx, Readiness readiness, String node, String role) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("node", node);
        body.put("role", role);
        body.put("ready", readiness.ready());
        body.put("reason", readiness.reason());
        readiness.data().forEach(body::putIfAbsent);
        ctx.status(readiness.ready() ? 200 : 503).json(body);
    }

    private static String role(String serviceName) {
        return serviceName.endsWith(SERVICE_SUFFIX)
                ? serviceName.substring(0, serviceName.length() - SERVICE_SUFFIX.length())
                : serviceName;
    }
}
