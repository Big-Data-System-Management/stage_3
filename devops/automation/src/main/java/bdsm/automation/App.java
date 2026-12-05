package bdsm.automation;

import bdsm.automation.architecture.domain.ChaosPlans;
import bdsm.automation.architecture.domain.SuiteSteps;
import bdsm.automation.architecture.model.CatalogEntry;
import bdsm.automation.architecture.model.Check;
import bdsm.automation.architecture.model.ClusterPlan;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.InstanceHealth;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.operations.BuildProject;
import bdsm.automation.architecture.model.RunSettings;
import bdsm.automation.architecture.operations.CheckCluster;
import bdsm.automation.architecture.operations.CheckIntegrity;
import bdsm.automation.architecture.operations.CheckNode;
import bdsm.automation.architecture.operations.ClusterStatus;
import bdsm.automation.architecture.operations.CollectLogs;
import bdsm.automation.architecture.operations.DeployCluster;
import bdsm.automation.architecture.operations.DeliverImages;
import bdsm.automation.architecture.operations.DeployNode;
import bdsm.automation.architecture.operations.DescribeNode;
import bdsm.automation.architecture.operations.ReadBookIds;
import bdsm.automation.architecture.operations.RequestBooks;
import bdsm.automation.architecture.operations.RunBenchmark;
import bdsm.automation.architecture.operations.RunChaosOnNode;
import bdsm.automation.architecture.operations.RunLoadOnNode;
import bdsm.automation.architecture.operations.StopCluster;
import bdsm.automation.architecture.operations.StopNode;
import bdsm.automation.architecture.ports.Agents;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.OperatingSystem;
import bdsm.automation.architecture.ports.Results;
import bdsm.automation.architecture.ports.Workspace;
import bdsm.automation.infrastructure.adapters.activemq.ActiveMqRest;
import bdsm.automation.infrastructure.adapters.consul.ConsulCatalog;
import bdsm.automation.infrastructure.adapters.docker.DockerCli;
import bdsm.automation.infrastructure.adapters.files.FileResults;
import bdsm.automation.infrastructure.adapters.files.FileWorkspace;
import bdsm.automation.infrastructure.adapters.files.PlanFile;
import bdsm.automation.infrastructure.adapters.http.AgentHttpClient;
import bdsm.automation.infrastructure.adapters.http.AgentServer;
import bdsm.automation.infrastructure.adapters.http.HttpClusterProbe;
import bdsm.automation.infrastructure.adapters.http.HttpHealthProbe;
import bdsm.automation.infrastructure.adapters.system.OperatingSystems;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class App {

    private static final String USAGE = """
            Usage:
              automation agent --token TOKEN [--port 7900] [--devops DIR] [--lab-prefix 10.22.]
              automation check  --plan FILE
              automation deploy --plan FILE [--design central|replicated] [--workers N]
              automation status --plan FILE [--design central|replicated]
              automation stop   --plan FILE [--design central|replicated] [--remove-data]
              automation logs   --plan FILE --node NAME --container NAME [--tail 200]
              automation build  [--skip-tests] [--devops DIR]
              automation deliver [--tag latest] [--push] [--devops DIR]
              automation books  --plan FILE [--run-id ID] [--count N] [--workers N] [--stall-min 3]
              automation load   --plan FILE --run-id ID [--users 8] [--warmup 10] [--duration 60] [--workers N]
                                [--chaos SPEC] [--notes TEXT]
              automation integrity   --plan FILE [--run-id ID] [--count N] [--workers N]
              automation collect-logs --plan FILE --label NAME
              automation suite  --plan FILE --steps FILE [--keep-going]
            Results go to --results DIR (results by default). Chaos SPEC: %s
            """.formatted(ChaosPlans.FORMAT);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private App() {
    }

    public static void main(String[] args) throws Exception {
        System.exit(run(args));
    }

    static int run(String[] args) throws Exception {
        if (args.length == 0) {
            System.err.print(USAGE);
            return 64;
        }
        Map<String, String> options = new HashMap<>();
        Set<String> flags = new HashSet<>();
        for (int i = 1; i < args.length; i++) {
            if (!args[i].startsWith("--")) throw new IllegalArgumentException("Unexpected argument " + args[i] + "\n" + USAGE);
            String name = args[i].substring(2);
            if (i + 1 < args.length && !args[i + 1].startsWith("--")) options.put(name, args[++i]);
            else flags.add(name);
        }
        int code = switch (args[0]) {
            case "agent" -> agent(options);
            case "check" -> check(plan(options));
            case "deploy" -> deploy(plan(options), options);
            case "status" -> status(plan(options));
            case "stop" -> stop(plan(options), flags.contains("remove-data"));
            case "logs" -> logs(plan(options), options);
            case "build" -> build(options, flags.contains("skip-tests"));
            case "deliver" -> deliver(options, flags.contains("push"));
            case "books" -> books(plan(options), options);
            case "load" -> load(plan(options), options);
            case "integrity" -> integrity(plan(options), options);
            case "collect-logs" -> collectLogs(plan(options), options);
            case "suite" -> suite(options, flags.contains("keep-going"));
            default -> {
                System.err.print(USAGE);
                yield 64;
            }
        };
        return code;
    }

    private static int agent(Map<String, String> options) throws Exception {
        OperatingSystem system = OperatingSystems.detect();
        Containers containers = new DockerCli(system);
        Workspace workspace = workspace(options);
        String prefix = options.getOrDefault("lab-prefix", "10.22.");
        int port = Integer.parseInt(options.getOrDefault("port", "7900"));
        Results scratch = new FileResults(Path.of(System.getProperty("java.io.tmpdir"), "stage3-automation"));
        AgentServer server = new AgentServer(port, options.get("token"), new DescribeNode(system, containers, prefix),
                new DeployNode(workspace, containers), new StopNode(workspace, containers), new CheckNode(system, containers, prefix),
                containers, new RunLoadOnNode(system, containers, scratch), new RunChaosOnNode(containers, new HttpHealthProbe()),
                new ReadBookIds(containers));
        server.start();
        log("Agent of " + system.hostName() + " on " + system.name() + " listening on port " + port
                + ", address " + system.address(prefix).orElse("not found with prefix " + prefix));
        Thread.currentThread().join();
        return 0;
    }

    private static int check(ClusterPlan plan) {
        boolean ok = true;
        for (Map.Entry<Node, List<Check>> entry : new CheckCluster(agents(plan)).execute(plan).entrySet()) {
            System.out.println("\n" + entry.getKey().name() + " (" + entry.getKey().address() + ")");
            for (Check check : entry.getValue()) {
                ok &= check.ok() || check.name().equals("Lab address");
                System.out.printf("  %-4s %-28s %s%n", check.ok() ? "PASS" : "FAIL", check.name(), check.detail());
            }
        }
        return ok ? 0 : 1;
    }

    private static int deploy(ClusterPlan plan, Map<String, String> options) throws InterruptedException {
        int workers = Integer.parseInt(options.getOrDefault("workers", String.valueOf(plan.workers().size())));
        log("Deploying the " + plan.design().folder() + " design with " + workers + " of " + plan.workers().size() + " workers");
        boolean ok = new DeployCluster(agents(plan), new ConsulCatalog(), App::log).execute(plan, workers);
        log(ok ? "Deployment finished" : "Deployment failed");
        return ok ? 0 : 1;
    }

    private static int status(ClusterPlan plan) {
        ClusterStatus status = new ClusterStatus(new HttpHealthProbe(), new ConsulCatalog());
        System.out.printf("%-10s %-10s %-7s %-6s %s%n", "node", "service", "status", "ready", "url");
        for (InstanceHealth instance : status.instances(plan)) {
            System.out.printf("%-10s %-10s %-7s %-6s %s%n", instance.node(), instance.service(), code(instance.status()),
                    code(instance.ready()), instance.url());
        }
        try {
            System.out.printf("%nConsul at %s:8500%n", plan.gateway().address());
            for (CatalogEntry entry : status.catalog(plan)) {
                System.out.printf("  %-10s %-20s %-8s %s:%d%n", entry.service(), entry.id(), entry.passing() ? "passing" : "critical",
                        entry.address(), entry.port());
            }
        } catch (RuntimeException e) {
            System.out.println("  " + e.getMessage());
            return 1;
        }
        return 0;
    }

    private static int stop(ClusterPlan plan, boolean removeData) {
        boolean ok = new StopCluster(agents(plan), App::log).execute(plan, removeData);
        log(ok ? "Cluster stopped" : "Some nodes could not be stopped");
        return ok ? 0 : 1;
    }

    private static int logs(ClusterPlan plan, Map<String, String> options) {
        Node node = plan.node(required(options, "node")).orElseThrow(() -> new IllegalArgumentException("No node " + options.get("node") + " in the plan"));
        System.out.print(agents(plan).logs(node, required(options, "container"), Integer.parseInt(options.getOrDefault("tail", "200"))));
        return 0;
    }

    private static int build(Map<String, String> options, boolean skipTests) {
        Containers containers = new DockerCli(OperatingSystems.detect());
        log("Building the services with Maven in " + BuildProject.MAVEN_IMAGE + (skipTests ? ", without tests" : ""));
        CommandResult result = new BuildProject(workspace(options), containers).execute(skipTests);
        System.out.print(result.output());
        log(result.ok() ? "Build finished" : "Build failed");
        return result.ok() ? 0 : 1;
    }

    private static int deliver(Map<String, String> options, boolean push) {
        Containers containers = new DockerCli(OperatingSystems.detect());
        boolean ok = new DeliverImages(workspace(options), containers, App::log).execute(options.getOrDefault("tag", "latest"), push);
        log(ok ? "Images ready" : "Delivery failed");
        return ok ? 0 : 1;
    }

    private static Workspace workspace(Map<String, String> options) {
        return new FileWorkspace(options.containsKey("devops") ? Path.of(options.get("devops")) : FileWorkspace.locate(Path.of("")));
    }

    private static int books(ClusterPlan plan, Map<String, String> options) throws InterruptedException {
        String runId = options.getOrDefault("run-id", plan.design().folder() + "-books");
        RequestBooks books = new RequestBooks(agents(plan), new ActiveMqRest(), new HttpClusterProbe(), results(options), App::log);
        boolean ok = books.execute(plan, runId, number(options, "count", 0), workers(plan, options),
                Duration.ofMinutes(number(options, "stall-min", 3)));
        log(ok ? "Every instance has every book" : "Some instances did not get every book");
        return ok ? 0 : 1;
    }

    private static int load(ClusterPlan plan, Map<String, String> options) throws InterruptedException {
        RunSettings run = new RunSettings(required(options, "run-id"), workers(plan, options), number(options, "users", 8),
                number(options, "warmup", 10), number(options, "duration", 60), ChaosPlans.parse(options.get("chaos")),
                options.getOrDefault("notes", ""));
        boolean ok = new RunBenchmark(agents(plan), new DockerCli(OperatingSystems.detect()), results(options), App::log).execute(plan, run);
        log(ok ? "Run " + run.runId() + " finished" : "Run " + run.runId() + " had errors");
        return ok ? 0 : 1;
    }

    private static int integrity(ClusterPlan plan, Map<String, String> options) throws InterruptedException {
        String runId = options.getOrDefault("run-id", plan.design().folder() + "-integrity");
        boolean ok = new CheckIntegrity(agents(plan), new HttpClusterProbe(), results(options), App::log)
                .execute(plan, runId, number(options, "count", 0), workers(plan, options));
        return ok ? 0 : 1;
    }

    private static int collectLogs(ClusterPlan plan, Map<String, String> options) {
        String label = required(options, "label");
        boolean ok = new CollectLogs(agents(plan), new ConsulCatalog(), results(options), App::log).execute(plan, label);
        return ok ? 0 : 1;
    }

    private static int suite(Map<String, String> options, boolean keepGoing) throws Exception {
        List<String> steps = Files.readAllLines(Path.of(required(options, "steps"))).stream()
                .map(String::strip).filter(line -> !line.isEmpty()).toList();
        int failed = 0;
        for (int i = 0; i < steps.size(); i++) {
            List<String> step = new ArrayList<>(SuiteSteps.split(steps.get(i)));
            if (step.get(0).equals("agent") || step.get(0).equals("suite")) throw new IllegalArgumentException("A suite cannot run " + step.get(0));
            step.addAll(List.of("--plan", required(options, "plan")));
            if (options.containsKey("results")) step.addAll(List.of("--results", options.get("results")));
            log("Step " + (i + 1) + "/" + steps.size() + ": " + steps.get(i));
            int code = run(step.toArray(String[]::new));
            if (code != 0) {
                failed++;
                log("Step " + (i + 1) + " failed with code " + code);
                if (!keepGoing) return code;
            }
        }
        log("Suite finished: " + (steps.size() - failed) + " of " + steps.size() + " steps succeeded");
        return failed == 0 ? 0 : 1;
    }

    private static Results results(Map<String, String> options) {
        return new FileResults(Path.of(options.getOrDefault("results", "results")));
    }

    private static int workers(ClusterPlan plan, Map<String, String> options) {
        return number(options, "workers", plan.workers().size());
    }

    private static int number(Map<String, String> options, String name, int fallback) {
        String value = options.get(name);
        if (value == null) return fallback;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--" + name + " must be a number, got " + value);
        }
    }

    private static ClusterPlan plan(Map<String, String> options) throws Exception {
        ClusterPlan plan = PlanFile.load(Path.of(required(options, "plan")));
        return options.containsKey("design") ? plan.withDesign(Design.parse(options.get("design"))) : plan;
    }

    private static Agents agents(ClusterPlan plan) {
        return new AgentHttpClient(plan.settings().agentPort(), plan.settings().token());
    }

    private static String required(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null) throw new IllegalArgumentException("Missing --" + name + "\n" + USAGE);
        return value;
    }

    private static String code(int status) {
        return status == 0 ? "down" : String.valueOf(status);
    }

    private static void log(String message) {
        System.out.println(LocalTime.now().format(TIME) + " " + message);
    }
}
