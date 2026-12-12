package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.ChaosStep;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.IntegrityRow;
import bdsm.automation.architecture.model.LoadOutcome;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.RunSettings;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class RunRecords {

    public static final String CONFIG_HEADER = "run_id,design,gateway,workers,worker_pcs,mongo_pcs,clients,client_pcs,"
            + "users_per_client,duration_s,notes,recorded_at,chaos";
    public static final String CPU_HEADER = "run_id,node,cpu_avg,cpu_max,samples";
    public static final String CHAOS_HEADER = "run_id,node,container,action,event,epoch_ms";
    public static final String BOOKS_HEADER = "run_id,instance,epoch_ms,books";
    public static final String BOOKS_SUMMARY_HEADER = "run_id,design,workers,requested,requested_at,instance,complete_at,books,seconds,books_per_s";
    public static final String INTEGRITY_HEADER = "run_id,instance,present,missing,errors,totals,missing_sample";
    public static final double BUSY_CLIENT_CPU = 95;

    private RunRecords() {
    }

    public static String config(ClusterPlan plan, RunSettings run, List<Node> clients, Instant recordedAt) {
        List<Node> workers = NodeLayout.activeWorkers(plan, run.activeWorkers());
        return CONFIG_HEADER + "\n" + String.join(",", run.runId(), plan.design().folder(), plan.gateway().address(),
                String.valueOf(workers.size()), names(workers), String.join(" ", plan.mongoNames()), String.valueOf(clients.size()),
                names(clients), String.valueOf(run.usersPerClient()), String.valueOf(run.durationSeconds()),
                quoted(run.notes()), recordedAt.toString(), quoted(chaos(run.chaos()))) + "\n";
    }

    public static String cpu(String runId, String node, LoadOutcome outcome) {
        return CPU_HEADER + "\n" + String.format(Locale.ROOT, "%s,%s,%.1f,%.1f,%d%n", runId, node, outcome.cpuAverage(),
                outcome.cpuMax(), outcome.cpuSamples());
    }

    public static String integrity(String runId, List<IntegrityRow> rows) {
        StringBuilder csv = new StringBuilder(INTEGRITY_HEADER).append('\n');
        for (IntegrityRow row : rows) {
            csv.append(String.join(",", runId, row.instance(), String.valueOf(row.present()), String.valueOf(row.missing().size()),
                    String.valueOf(row.errors()), row.totals().stream().map(String::valueOf).collect(Collectors.joining(" ")),
                    row.missing().stream().limit(20).map(String::valueOf).collect(Collectors.joining(" ")))).append('\n');
        }
        return csv.toString();
    }

    public static String chaos(List<ChaosStep> steps) {
        return steps.stream().map(step -> step.node() + ":" + String.join("+", step.containers()) + ":" + step.action().label()
                + ":" + step.downSeconds() + "@" + step.atSecond()).collect(Collectors.joining(";"));
    }

    private static String names(List<Node> nodes) {
        return nodes.stream().map(Node::name).collect(Collectors.joining(" "));
    }

    private static String quoted(String value) {
        return "\"" + (value == null ? "" : value.replace('"', '\'')) + "\"";
    }
}
