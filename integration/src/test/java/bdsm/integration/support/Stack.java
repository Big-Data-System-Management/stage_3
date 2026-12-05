package bdsm.integration.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public final class Stack {

    private static final long TIMEOUT_MINUTES = 3;
    private static final String PREFIX = "stage3-";

    private Stack() {
    }

    public static void start(String service) throws Exception {
        start(service, 1);
    }

    public static void start(String service, int replicas) throws Exception {
        String main = PREFIX + service;
        docker("start", main);
        if (replicas < 2) return;
        String image = docker("inspect", "--format", "{{.Config.Image}}", main).strip();
        String network = docker("inspect", "--format", "{{range $name, $settings := .NetworkSettings.Networks}}{{$name}} {{end}}", main)
                .strip().split("\\s+")[0];
        List<String> environment = docker("inspect", "--format", "{{range .Config.Env}}{{println .}}{{end}}", main)
                .lines().filter(line -> !line.isBlank()).toList();
        for (int replica = 2; replica <= replicas; replica++) {
            String name = replica(service, replica);
            run(List.of(Settings.DOCKER, "rm", "-f", name), false);
            List<String> command = new ArrayList<>(List.of(Settings.DOCKER, "run", "-d", "--name", name,
                    "--network", network, "--volumes-from", main));
            for (String variable : environment) command.addAll(List.of("-e", instance(variable, replica)));
            command.add(image);
            run(command, true);
        }
    }

    public static void stop(String service) throws Exception {
        for (String container : containers(service)) {
            if (container.equals(PREFIX + service)) docker("stop", container);
            else docker("rm", "-f", container);
        }
    }

    public static void feeder(String... arguments) throws Exception {
        List<String> command = new ArrayList<>(List.of(javaCommand(), "-jar", Settings.FEEDER_JAR.toString()));
        command.addAll(List.of(arguments));
        run(command, true);
    }

    public static long logLines(String service, String text) throws Exception {
        long matches = 0;
        for (String container : containers(service)) matches += count(container, text);
        return matches;
    }

    public static long logLinesOfReplica(String service, int replica, String text) throws Exception {
        return count(replica(service, replica), text);
    }

    private static long count(String container, String text) throws Exception {
        return docker("logs", container).lines().filter(line -> line.contains(text)).count();
    }

    private static List<String> containers(String service) throws Exception {
        String main = PREFIX + service;
        return docker("ps", "-a", "--filter", "name=" + main, "--format", "{{.Names}}").lines()
                .map(String::strip)
                .filter(name -> name.equals(main) || name.matches(Pattern.quote(main) + "-\\d+"))
                .sorted()
                .toList();
    }

    private static String replica(String service, int replica) {
        return replica == 1 ? PREFIX + service : PREFIX + service + "-" + replica;
    }

    private static String instance(String variable, int replica) {
        if (!variable.startsWith("INSTANCE_ID=") || !variable.endsWith("-1")) return variable;
        return variable.substring(0, variable.length() - 2) + "-" + replica;
    }

    private static String docker(String... arguments) throws Exception {
        List<String> command = new ArrayList<>(List.of(Settings.DOCKER));
        command.addAll(List.of(arguments));
        return run(command, true);
    }

    private static String run(List<String> command, boolean check) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command)
                .directory(Settings.ROOT.toFile())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new AssertionError("Timed out: " + command);
        }
        if (check && process.exitValue() != 0) {
            throw new AssertionError("Exit code " + process.exitValue() + ": " + command + "\n" + output.strip());
        }
        return output;
    }

    private static String javaCommand() {
        return ProcessHandle.current().info().command().orElse("java");
    }
}
