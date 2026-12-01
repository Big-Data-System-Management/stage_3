package bdsm.integration.load;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public final class ClusterLoad {

    static final String HEADER = "run_id,node,user,sent_ms,latency_us,status,target,request_id,window_s";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final long NANOS_PER_MS = 1_000_000L;

    private final String runId;
    private final String node;
    private final List<String> targets;
    private final List<String> queries;
    private final int users;
    private final int warmupSeconds;
    private final int durationSeconds;
    private final long seed;
    private final long startAt;
    private final Path out;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final AtomicInteger nextTarget = new AtomicInteger();

    private ClusterLoad(Options options) throws IOException {
        runId = options.get("run-id");
        node = options.get("node", System.getenv().getOrDefault("NODE_ID", InetAddress.getLocalHost().getHostName()));
        targets = List.of(options.get("targets").split(","));
        queries = Files.readAllLines(Path.of(options.get("queries"))).stream().map(String::strip)
                .filter(line -> !line.isEmpty()).toList();
        users = options.getInt("users");
        warmupSeconds = options.getInt("warmup-s", 10);
        durationSeconds = options.getInt("duration-s", 60);
        seed = Long.parseLong(options.get("seed", "1"));
        startAt = Long.parseLong(options.get("start-at", "0"));
        out = Path.of(options.get("out-dir")).resolve(runId + "-" + node + ".csv");
    }

    public static void main(String[] args) throws Exception {
        ClusterLoad load = new ClusterLoad(new Options(args));
        load.run();
        System.exit(0);
    }

    private void run() throws Exception {
        Files.createDirectories(out.getParent());
        long wait = startAt - System.currentTimeMillis();
        if (startAt > 0 && wait < 0) {
            System.out.printf(Locale.ROOT, "[load] %s: the start time passed %d ms ago, starting now%n", node, -wait);
        } else if (wait > 0) {
            System.out.printf(Locale.ROOT, "[load] %s: waiting %.1f s until %s%n", node, wait / 1000.0, Instant.ofEpochMilli(startAt));
            Thread.sleep(wait);
        }
        long start = System.nanoTime();
        long measureFrom = start + warmupSeconds * 1_000_000_000L;
        long stopAt = measureFrom + durationSeconds * 1_000_000_000L;
        long epochAtStart = System.currentTimeMillis();
        List<List<String>> rows = new ArrayList<>();
        CountDownLatch finished = new CountDownLatch(users);
        for (int user = 0; user < users; user++) {
            List<String> ofUser = new ArrayList<>();
            rows.add(ofUser);
            int id = user;
            Thread thread = new Thread(() -> {
                simulateUser(id, new Random(seed + id + node.hashCode()), start, epochAtStart, measureFrom, stopAt, ofUser);
                finished.countDown();
            });
            thread.setDaemon(true);
            thread.start();
        }
        finished.await();
        write(rows);
    }

    private void simulateUser(int user, Random random, long start, long epochAtStart, long measureFrom, long stopAt,
                              List<String> rows) {
        while (System.nanoTime() < stopAt) {
            String target = targets.get(Math.floorMod(nextTarget.getAndIncrement(), targets.size()));
            String query = queries.get(random.nextInt(queries.size()));
            long sent = System.nanoTime();
            Response response = send(target + "/search?" + query);
            long received = System.nanoTime();
            if (sent < measureFrom || received > stopAt) continue;
            long sentMs = epochAtStart + (sent - start) / NANOS_PER_MS;
            rows.add(String.join(",", runId, node, String.valueOf(user), String.valueOf(sentMs),
                    String.valueOf((received - sent) / 1000), String.valueOf(response.status()), target,
                    response.requestId(), String.valueOf(durationSeconds)));
        }
    }

    private Response send(String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT).GET().build();
        try {
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            return new Response(response.statusCode(), response.headers().firstValue("X-Request-Id").orElse(""));
        } catch (IOException e) {
            return new Response(0, "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Response(0, "");
        }
    }

    private void write(List<List<String>> rows) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        rows.forEach(lines::addAll);
        Files.write(out, lines);
        long errors = rows.stream().flatMap(List::stream).filter(line -> !line.split(",")[5].equals("200")).count();
        long[] latencies = rows.stream().flatMap(List::stream).mapToLong(line -> Long.parseLong(line.split(",")[4])).toArray();
        ResultWriter.Statistics stats = ResultWriter.statistics(latencies);
        System.out.printf(Locale.ROOT, "[load] %s: %d requests in %d s (%.1f/s), p50 %.2f ms, p95 %.2f ms, %d errors -> %s%n",
                node, latencies.length, durationSeconds, latencies.length / (double) durationSeconds,
                stats.p50() / 1000, stats.p95() / 1000, errors, out);
    }

    private record Response(int status, String requestId) {
    }
}
