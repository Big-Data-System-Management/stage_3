package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.Images;
import bdsm.automation.architecture.domain.NodeLayout;
import bdsm.automation.architecture.domain.RunRecords;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.IntegrityRow;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.ports.Agents;
import bdsm.automation.architecture.ports.ClusterProbe;
import bdsm.automation.architecture.ports.Results;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class CheckIntegrity {

    public static final List<String> QUERIES = List.of("whale", "love war", "independence", "science", "king queen");

    private final Agents agents;
    private final ClusterProbe probe;
    private final Results results;
    private final Consumer<String> progress;

    public CheckIntegrity(Agents agents, ClusterProbe probe, Results results, Consumer<String> progress) {
        this.agents = agents;
        this.probe = probe;
        this.results = results;
        this.progress = progress;
    }

    public boolean execute(ClusterPlan plan, String runId, int count, int activeWorkers) throws InterruptedException {
        List<Integer> all = agents.bookIds(plan.gateway(), Images.books(plan.settings()));
        List<Integer> ids = count > 0 && count < all.size() ? all.subList(0, count) : all;
        List<Node> workers = NodeLayout.activeWorkers(plan, activeWorkers);
        ExecutorService executor = Executors.newFixedThreadPool(workers.size());
        List<IntegrityRow> rows = new ArrayList<>();
        try {
            List<Future<IntegrityRow>> futures = new ArrayList<>();
            for (Node worker : workers) futures.add(executor.submit(() -> check(worker, ids)));
            for (Future<IntegrityRow> future : futures) rows.add(future.get());
        } catch (ExecutionException e) {
            throw new IllegalStateException("Integrity check failed: " + e.getCause().getMessage(), e.getCause());
        } finally {
            executor.shutdownNow();
        }
        boolean complete = rows.stream().allMatch(row -> row.missing().isEmpty() && row.errors() == 0);
        boolean consistent = rows.stream().map(IntegrityRow::totals).distinct().count() == 1;
        for (IntegrityRow row : rows) {
            progress.accept(String.format("%-8s present %d, missing %d, errors %d, totals %s%s", row.instance(), row.present(),
                    row.missing().size(), row.errors(), row.totals(), row.missing().isEmpty() ? "" : ", for example "
                            + row.missing().stream().limit(10).map(String::valueOf).collect(Collectors.joining(" "))));
        }
        progress.accept("Checked " + ids.size() + " books on " + rows.size() + " search instances: complete=" + complete
                + " consistent=" + consistent + " (queries " + QUERIES + ")");
        results.write(runId, runId + "-integrity.csv", RunRecords.integrity(runId, rows));
        return complete && consistent;
    }

    private IntegrityRow check(Node worker, List<Integer> ids) {
        String url = "http://" + worker.address() + ":7003";
        List<Integer> missing = new ArrayList<>();
        int errors = 0;
        for (int id : ids) {
            int status = probe.bookStatus(url, id);
            if (status == 404) missing.add(id);
            else if (status != 200) errors++;
        }
        List<Long> totals = QUERIES.stream().map(query -> probe.total(url, query).orElse(-1)).toList();
        return new IntegrityRow(worker.name(), ids.size() - missing.size() - errors, missing, errors, totals);
    }
}
