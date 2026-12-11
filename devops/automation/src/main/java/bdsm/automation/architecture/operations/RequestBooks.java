package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.Images;
import bdsm.automation.architecture.domain.NodeLayout;
import bdsm.automation.architecture.domain.RunRecords;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.ports.Agents;
import bdsm.automation.architecture.ports.BookRequests;
import bdsm.automation.architecture.ports.ClusterProbe;
import bdsm.automation.architecture.ports.Results;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class RequestBooks {

    private static final long POLL_MS = 2_000;
    private static final long REPORT_MS = 10_000;
    private static final String DATALAKE = "datalake";
    private static final Duration ANSWER_WAIT = Duration.ofSeconds(30);

    private final Agents agents;
    private final BookRequests requests;
    private final ClusterProbe probe;
    private final Results results;
    private final Consumer<String> progress;

    public RequestBooks(Agents agents, BookRequests requests, ClusterProbe probe, Results results, Consumer<String> progress) {
        this.agents = agents;
        this.requests = requests;
        this.probe = probe;
        this.results = results;
        this.progress = progress;
    }

    public boolean execute(ClusterPlan plan, String runId, int count, int activeWorkers, Duration stall) throws InterruptedException {
        List<Integer> ids = agents.bookIds(plan.gateway(), Images.books(plan.settings()));
        if (count > 0 && count < ids.size()) ids = ids.subList(0, count);
        List<Node> workers = NodeLayout.activeWorkers(plan, activeWorkers);
        Map<String, String> instances = new LinkedHashMap<>();
        instances.put(DATALAKE, "http://" + workers.get(0).address() + ":7001");
        for (Node worker : workers) instances.put(worker.name(), "http://" + worker.address() + ":7003");
        List<String> silent = silentInstances(instances, stall.compareTo(ANSWER_WAIT) < 0 ? stall : ANSWER_WAIT);
        if (!silent.isEmpty()) {
            progress.accept("No book count from " + String.join(", ", silent) + ". Check that the services are running and that"
                    + " the image is current: the workers must answer /ready and ingestion /ingest/list with their books.");
            return false;
        }
        int target = ids.size();
        long requestedAt = System.currentTimeMillis();
        requests.request(plan.gateway().address(), ids, "automation");
        progress.accept(String.format(Locale.ROOT, "Requested %d books (first %d, last %d) in %.1f s", target, ids.get(0),
                ids.get(ids.size() - 1), (System.currentTimeMillis() - requestedAt) / 1000.0));

        StringBuilder timeline = new StringBuilder(RunRecords.BOOKS_HEADER).append('\n');
        Map<String, Long> books = new LinkedHashMap<>();
        Map<String, Long> completeAt = new LinkedHashMap<>();
        long lastChange = System.currentTimeMillis();
        long lastReport = 0;
        while (completeAt.size() < instances.size() && System.currentTimeMillis() - lastChange < stall.toMillis()) {
            Thread.sleep(POLL_MS);
            long now = System.currentTimeMillis();
            for (Map.Entry<String, String> instance : instances.entrySet()) {
                OptionalLong value = count(instance.getKey(), instance.getValue());
                if (value.isEmpty()) continue;
                Long previous = books.put(instance.getKey(), value.getAsLong());
                if (previous == null || previous != value.getAsLong()) lastChange = now;
                timeline.append(String.join(",", runId, instance.getKey(), String.valueOf(now), String.valueOf(value.getAsLong()))).append('\n');
                if (value.getAsLong() >= target) completeAt.putIfAbsent(instance.getKey(), now);
            }
            if (now - lastReport >= REPORT_MS) {
                lastReport = now;
                progress.accept(instances.keySet().stream().map(name -> name + " " + books.getOrDefault(name, 0L) + "/" + target)
                        .collect(Collectors.joining("  ")));
            }
        }
        results.write(runId, runId + "-books.csv", timeline.toString());
        StringBuilder summary = new StringBuilder(RunRecords.BOOKS_SUMMARY_HEADER).append('\n');
        for (String name : instances.keySet()) {
            Long done = completeAt.get(name);
            long reached = books.getOrDefault(name, 0L);
            double seconds = ((done == null ? System.currentTimeMillis() : done) - requestedAt) / 1000.0;
            summary.append(String.format(Locale.ROOT, "%s,%s,%d,%d,%d,%s,%s,%d,%.1f,%.2f%n", runId, plan.design().folder(), workers.size(),
                    target, requestedAt, name, done == null ? "" : String.valueOf(done), reached, seconds, reached / seconds));
            progress.accept(String.format(Locale.ROOT, "%-9s %s %d/%d books in %.1f s (%.1f books/s)", name,
                    done == null ? "INCOMPLETE" : "complete", reached, target, seconds, reached / seconds));
        }
        results.write(runId, runId + "-books-summary.csv", summary.toString());
        progress.accept("Saved " + runId + "-books.csv and " + runId + "-books-summary.csv in " + results.folder(runId));
        boolean complete = completeAt.size() == instances.size();
        progress.accept(complete ? "Every instance has every book" : "Some instances did not get every book");
        return complete;
    }

    private List<String> silentInstances(Map<String, String> instances, Duration wait) throws InterruptedException {
        long deadline = System.currentTimeMillis() + wait.toMillis();
        List<String> silent = new ArrayList<>();
        while (true) {
            silent.clear();
            for (Map.Entry<String, String> instance : instances.entrySet()) {
                if (count(instance.getKey(), instance.getValue()).isEmpty()) {
                    silent.add(instance.getKey() + " (" + instance.getValue() + (instance.getKey().equals(DATALAKE) ? "/ingest/list" : "/ready") + ")");
                }
            }
            if (silent.isEmpty() || System.currentTimeMillis() >= deadline) return silent;
            Thread.sleep(POLL_MS);
        }
    }

    private OptionalLong count(String name, String url) {
        return name.equals(DATALAKE) ? probe.storedBooks(url) : probe.readyBooks(url);
    }
}
