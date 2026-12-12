package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.LoadOrder;
import bdsm.automation.architecture.model.LoadOutcome;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.OperatingSystem;
import bdsm.automation.architecture.ports.Results;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class RunLoadOnNode {

    private static final long CPU_SAMPLE_MS = 2_000;
    private static final Duration EXTRA_TIME = Duration.ofMinutes(5);

    private final OperatingSystem system;
    private final Containers containers;
    private final Results scratch;

    public RunLoadOnNode(OperatingSystem system, Containers containers, Results scratch) {
        this.system = system;
        this.containers = containers;
        this.scratch = scratch;
    }

    public LoadOutcome execute(LoadOrder order) throws InterruptedException {
        long startAt = System.currentTimeMillis() + order.startInMs();
        String folder = order.runId() + "-" + order.node() + "-" + startAt;
        String file = order.runId() + "-" + order.node() + ".csv";
        List<String> arguments = List.of("--run-id", order.runId(), "--node", order.node(), "--targets", order.target(),
                "--queries", "/app/queries.txt", "--users", String.valueOf(order.users()),
                "--warmup-s", String.valueOf(order.warmupSeconds()), "--duration-s", String.valueOf(order.durationSeconds()),
                "--start-at", String.valueOf(startAt), "--out-dir", "/results");
        List<double[]> samples = new ArrayList<>();
        Thread sampler = new Thread(() -> sample(samples), "cpu-sampler");
        sampler.setDaemon(true);
        sampler.start();
        Duration timeout = Duration.ofMillis(order.startInMs()).plusSeconds(order.warmupSeconds() + order.durationSeconds()).plus(EXTRA_TIME);
        CommandResult result = containers.runImage(order.image(), Map.of("ROLE", "loadgen", "JAVA_OPTS", "-Xmx512m"),
                scratch.folder(folder), "/results", arguments, timeout);
        sampler.interrupt();
        sampler.join(5_000);
        double[] cpu = cpu(samples, startAt + order.warmupSeconds() * 1000L);
        String requests = scratch.read(folder, file).orElse("");
        boolean ok = result.ok() && !requests.isBlank();
        return new LoadOutcome(ok, result.output(), requests, cpu[0], cpu[1], (int) cpu[2]);
    }

    private void sample(List<double[]> samples) {
        while (!Thread.currentThread().isInterrupted()) {
            double load = system.cpuLoad();
            if (load >= 0) {
                synchronized (samples) {
                    samples.add(new double[]{System.currentTimeMillis(), load});
                }
            }
            try {
                Thread.sleep(CPU_SAMPLE_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    static double[] cpu(List<double[]> samples, long measureFrom) {
        List<double[]> measured;
        synchronized (samples) {
            measured = samples.stream().filter(sample -> sample[0] >= measureFrom).toList();
            if (measured.isEmpty()) measured = List.copyOf(samples);
        }
        if (measured.isEmpty()) return new double[]{-1, -1, 0};
        double sum = 0;
        double max = 0;
        for (double[] sample : measured) {
            sum += sample[1];
            max = Math.max(max, sample[1]);
        }
        return new double[]{sum / measured.size(), max, measured.size()};
    }
}
