package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.domain.ChaosPlans;
import bdsm.automation.architecture.domain.Images;
import bdsm.automation.architecture.domain.RunRecords;
import bdsm.automation.architecture.model.ChaosOrder;
import bdsm.automation.architecture.model.ChaosOutcome;
import bdsm.automation.architecture.model.ChaosStep;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.LoadOrder;
import bdsm.automation.architecture.model.LoadOutcome;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.RunSettings;
import bdsm.automation.architecture.ports.Agents;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.Results;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

public class RunBenchmark {

    private static final long LEAD_MS = 15_000;
    private static final int CHECK_TIMEOUT_S = 600;

    private final Agents agents;
    private final Containers localContainers;
    private final Results results;
    private final Consumer<String> progress;

    public RunBenchmark(Agents agents, Containers localContainers, Results results, Consumer<String> progress) {
        this.agents = agents;
        this.localContainers = localContainers;
        this.results = results;
        this.progress = progress;
    }

    public boolean execute(ClusterPlan plan, RunSettings run) throws InterruptedException {
        List<Node> clients = plan.clients().isEmpty() ? List.of(plan.gateway()) : plan.clients();
        List<Node> chaosNodes = new ArrayList<>();
        for (ChaosStep step : run.chaos()) {
            chaosNodes.add(plan.node(step.node()).orElseThrow(() -> new IllegalArgumentException("No node " + step.node() + " in the plan")));
        }
        String runId = run.runId();
        for (String stale : List.of("summary.csv", "timeline.csv")) results.delete(runId, stale);
        results.write(runId, runId + "-config.csv", RunRecords.config(plan, run, clients, Instant.now()));
        String target = "http://" + plan.gateway().address() + ":" + plan.settings().gatewayPort();
        String image = Images.worker(plan.settings());
        progress.accept(String.format(Locale.ROOT, "Run %s: %d clients x %d users against %s, warm-up %d s, measured %d s%s", runId,
                clients.size(), run.usersPerClient(), target, run.warmupSeconds(), run.durationSeconds(),
                run.chaos().isEmpty() ? "" : ", chaos " + RunRecords.chaos(run.chaos())));

        ExecutorService executor = Executors.newCachedThreadPool();
        try {
            List<Future<LoadOutcome>> loads = new ArrayList<>();
            for (Node client : clients) {
                LoadOrder order = new LoadOrder(runId, client.name(), target, run.usersPerClient(), run.warmupSeconds(),
                        run.durationSeconds(), LEAD_MS, image);
                loads.add(executor.submit(() -> agents.load(client, order)));
            }
            List<Future<ChaosOutcome>> chaos = new ArrayList<>();
            for (int i = 0; i < run.chaos().size(); i++) {
                ChaosStep step = run.chaos().get(i);
                Node node = chaosNodes.get(i);
                ChaosOrder order = new ChaosOrder(runId, node.name(), step.containers(), step.action(), step.downSeconds(),
                        LEAD_MS + (run.warmupSeconds() + step.atSecond()) * 1000L, ChaosPlans.checkUrls(step.containers(), plan.settings().searchCheckPath()),
                        CHECK_TIMEOUT_S);
                chaos.add(executor.submit(() -> agents.chaos(node, order)));
            }
            boolean ok = true;
            for (int i = 0; i < clients.size(); i++) {
                Node client = clients.get(i);
                LoadOutcome outcome = outcome(loads.get(i), client);
                if (outcome == null || !outcome.ok()) {
                    ok = false;
                    progress.accept("The load of " + client.name() + " failed:\n" + (outcome == null ? "" : outcome.output()));
                    continue;
                }
                results.write(runId, runId + "-" + client.name() + ".csv", outcome.requests());
                results.write(runId, runId + "-cpu-" + client.name() + ".csv", RunRecords.cpu(runId, client.name(), outcome));
                progress.accept(String.format(Locale.ROOT, "CPU of %s: average %.1f %%, maximum %.1f %% (%d samples)%s", client.name(),
                        outcome.cpuAverage(), outcome.cpuMax(), outcome.cpuSamples(),
                        outcome.cpuMax() >= RunRecords.BUSY_CLIENT_CPU ? ": this client may be the bottleneck, not the cluster" : ""));
            }
            for (int i = 0; i < chaos.size(); i++) {
                Node node = chaosNodes.get(i);
                ChaosOutcome outcome = outcome(chaos.get(i), node);
                if (outcome == null) {
                    ok = false;
                    continue;
                }
                results.write(runId, runId + "-chaos-" + node.name() + "-" + (i + 1) + ".csv", outcome.events());
                if (!outcome.ok() || !outcome.output().isBlank()) progress.accept("Chaos on " + node.name() + ": " + outcome.output().strip());
                ok &= outcome.ok();
            }
            return report(runId, image) && ok;
        } finally {
            executor.shutdownNow();
        }
    }

    private boolean report(String runId, String image) {
        CommandResult report = localContainers.runImage(image, Map.of("ROLE", "loadreport"), results.folder(runId), "/results",
                List.of("--dir", "/results", "--run-id", runId, "--out", "/results/summary.csv", "--timeline", "/results/timeline.csv"),
                Duration.ofMinutes(10));
        if (!report.ok()) {
            progress.accept("The report of " + runId + " failed:\n" + report.output());
            return false;
        }
        progress.accept("Summary of " + runId + ":\n" + results.read(runId, "summary.csv").orElse("(missing)").strip());
        progress.accept("Saved in " + results.folder(runId));
        return true;
    }

    private <T> T outcome(Future<T> future, Node node) throws InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException e) {
            progress.accept("No result from " + node.name() + ": " + e.getCause().getMessage());
            return null;
        }
    }
}
