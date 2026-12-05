package bdsm.integration.load;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

public final class ClusterReport {

    static final String CHAOS_HEADER = "run_id,node,container,action,event,epoch_ms";
    static final String TIMELINE_HEADER = "run_id,second,requests,errors,p95_ms,events";

    static final String HEADER = "run_id,nodes,requests,errors,window_s,throughput,mean_ms,p50_ms,p95_ms,p99_ms,"
            + "first_sent_ms,last_sent_ms,start_spread_ms,per_node";

    public static void main(String[] args) throws Exception {
        Options options = new Options(args);
        Path dir = Path.of(options.get("dir"));
        String runId = options.get("run-id", "");
        Path out = Path.of(options.get("out", dir.resolve("summary.csv").toString()));
        Map<String, List<String[]>> byRun = read(dir, runId);
        if (byRun.isEmpty()) {
            System.err.println("[report] No raw files" + (runId.isEmpty() ? "" : " for run " + runId) + " in " + dir);
            System.exit(1);
        }
        if (Files.notExists(out)) Files.writeString(out, HEADER + "\n");
        for (Map.Entry<String, List<String[]>> run : byRun.entrySet()) {
            String line = summarize(run.getKey(), run.getValue());
            Files.writeString(out, line + "\n", StandardOpenOption.APPEND);
            System.out.println("[report] " + line);
        }
        String timeline = options.get("timeline", "");
        if (!timeline.isEmpty()) {
            List<String> lines = new ArrayList<>();
            lines.add(TIMELINE_HEADER);
            for (Map.Entry<String, List<String[]>> run : byRun.entrySet()) {
                lines.addAll(timeline(run.getKey(), run.getValue(), chaosEvents(dir, run.getKey())));
            }
            Files.write(Path.of(timeline), lines);
            System.out.println("[report] Timeline in " + timeline);
        }
    }

    static List<String[]> chaosEvents(Path dir, String runId) throws IOException {
        List<String[]> events = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".csv")).sorted().toList()) {
                List<String> lines = Files.readAllLines(file);
                if (lines.isEmpty() || !lines.get(0).equals(CHAOS_HEADER)) continue;
                for (String line : lines.subList(1, lines.size())) {
                    String[] row = line.split(",", -1);
                    if (row[0].equals(runId)) events.add(row);
                }
            }
        }
        return events;
    }

    static List<String> timeline(String runId, List<String[]> rows, List<String[]> events) {
        Map<Long, List<Long>> latencies = new TreeMap<>();
        Map<Long, Long> errors = new TreeMap<>();
        Map<Long, List<String>> marks = new TreeMap<>();
        for (String[] row : rows) {
            long second = Long.parseLong(row[3]) / 1000;
            latencies.computeIfAbsent(second, key -> new ArrayList<>()).add(Long.parseLong(row[4]));
            if (!row[5].equals("200")) errors.merge(second, 1L, Long::sum);
        }
        for (String[] event : events) {
            long second = Long.parseLong(event[5]) / 1000;
            marks.computeIfAbsent(second, key -> new ArrayList<>()).add(event[2] + ":" + event[3] + ":" + event[4]);
            latencies.computeIfAbsent(second, key -> new ArrayList<>());
        }
        List<String> lines = new ArrayList<>();
        for (Map.Entry<Long, List<Long>> entry : latencies.entrySet()) {
            long[] values = entry.getValue().stream().mapToLong(Long::longValue).toArray();
            double p95 = ResultWriter.statistics(values).p95() / 1000;
            lines.add(String.format(Locale.ROOT, "%s,%d,%d,%d,%.3f,%s", runId, entry.getKey(), values.length,
                    errors.getOrDefault(entry.getKey(), 0L), p95, String.join(" ", marks.getOrDefault(entry.getKey(), List.of()))));
        }
        return lines;
    }

    static Map<String, List<String[]>> read(Path dir, String runId) throws IOException {
        Map<String, List<String[]>> byRun = new TreeMap<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".csv")).sorted().toList()) {
                List<String> lines = Files.readAllLines(file);
                if (lines.isEmpty() || !lines.get(0).equals(ClusterLoad.HEADER)) continue;
                for (String line : lines.subList(1, lines.size())) {
                    String[] row = line.split(",", -1);
                    if (runId.isEmpty() || row[0].equals(runId)) byRun.computeIfAbsent(row[0], key -> new ArrayList<>()).add(row);
                }
            }
        }
        return byRun;
    }

    static String summarize(String runId, List<String[]> rows) {
        Map<String, long[]> perNode = new TreeMap<>();
        long[] latencies = new long[rows.size()];
        long errors = 0;
        long firstSent = Long.MAX_VALUE;
        long lastSent = Long.MIN_VALUE;
        int window = 0;
        for (int i = 0; i < rows.size(); i++) {
            String[] row = rows.get(i);
            latencies[i] = Long.parseLong(row[4]);
            boolean failed = !row[5].equals("200");
            if (failed) errors++;
            long sent = Long.parseLong(row[3]);
            firstSent = Math.min(firstSent, sent);
            lastSent = Math.max(lastSent, sent);
            window = Math.max(window, Integer.parseInt(row[8]));
            long[] node = perNode.computeIfAbsent(row[1], key -> new long[]{0, 0, Long.MAX_VALUE});
            node[0]++;
            if (failed) node[1]++;
            node[2] = Math.min(node[2], sent);
        }
        long earliest = perNode.values().stream().mapToLong(node -> node[2]).min().orElse(0);
        long latest = perNode.values().stream().mapToLong(node -> node[2]).max().orElse(0);
        List<String> nodes = new ArrayList<>();
        perNode.forEach((name, node) -> nodes.add(name + ":" + node[0] + "/" + node[1]));
        ResultWriter.Statistics stats = ResultWriter.statistics(latencies);
        return String.format(Locale.ROOT, "%s,%d,%d,%d,%d,%.1f,%.3f,%.3f,%.3f,%.3f,%d,%d,%d,%s",
                runId, perNode.size(), rows.size(), errors, window, rows.size() / (double) window,
                stats.mean() / 1000, stats.p50() / 1000, stats.p95() / 1000, stats.p99() / 1000,
                firstSent, lastSent, latest - earliest, String.join(" ", nodes));
    }
}
