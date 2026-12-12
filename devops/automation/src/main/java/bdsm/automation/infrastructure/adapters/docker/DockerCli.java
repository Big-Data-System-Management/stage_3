package bdsm.automation.infrastructure.adapters.docker;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.ContainerState;
import bdsm.automation.architecture.model.DockerInfo;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.OperatingSystem;

import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class DockerCli implements Containers {

    private static final Duration SHORT = Duration.ofSeconds(30);
    private static final Duration LONG = Duration.ofMinutes(20);

    private final OperatingSystem system;
    private final String docker;

    public DockerCli(OperatingSystem system) {
        this.system = system;
        this.docker = system.dockerExecutable();
    }

    @Override
    public Optional<DockerInfo> info() {
        CommandResult info = docker(List.of("info", "--format", "{{.ServerVersion}}|{{.KernelVersion}}|{{.NCPU}}|{{.MemTotal}}"), null, SHORT);
        if (!info.ok()) return Optional.empty();
        String[] parts = info.output().strip().split("\\|");
        if (parts.length < 4) return Optional.empty();
        CommandResult compose = docker(List.of("compose", "version", "--short"), null, SHORT);
        return Optional.of(new DockerInfo(parts[0], parts[1], Integer.parseInt(parts[2].strip()), Long.parseLong(parts[3].strip()),
                compose.ok() ? compose.output().strip() : ""));
    }

    @Override
    public CommandResult pull(Path composeFile, List<String> profiles) {
        return compose(composeFile, profiles, List.of("pull"), LONG);
    }

    @Override
    public CommandResult up(Path composeFile, List<String> profiles) {
        return compose(composeFile, profiles, List.of("up", "-d"), LONG);
    }

    @Override
    public CommandResult down(Path composeFile, List<String> profiles, boolean removeVolumes) {
        List<String> arguments = new ArrayList<>(List.of("down", "--remove-orphans"));
        if (removeVolumes) arguments.add("-v");
        return compose(composeFile, profiles, arguments, LONG);
    }

    @Override
    public CommandResult runOnce(Path composeFile, List<String> profiles, String service) {
        return compose(composeFile, profiles, List.of("run", "--rm", service), LONG);
    }

    @Override
    public List<ContainerState> list(String namePrefix) {
        CommandResult result = docker(List.of("ps", "-a", "--filter", "name=" + namePrefix,
                "--format", "{{.Names}}|{{.Image}}|{{.State}}|{{.Status}}"), null, SHORT);
        if (!result.ok()) return List.of();
        List<ContainerState> containers = new ArrayList<>();
        for (String line : result.output().split("\\R")) {
            String[] parts = line.strip().split("\\|", 4);
            if (parts.length == 4 && parts[0].startsWith(namePrefix)) {
                containers.add(new ContainerState(parts[0], parts[1], parts[2], parts[3]));
            }
        }
        return containers;
    }

    @Override
    public Optional<String> health(String container) {
        CommandResult result = docker(List.of("inspect", "-f", "{{if .State.Health}}{{.State.Health.Status}}{{end}}", container), null, SHORT);
        String value = result.output().strip();
        return result.ok() && !value.isEmpty() ? Optional.of(value) : Optional.empty();
    }

    @Override
    public CommandResult stop(List<String> containers) {
        return containers.isEmpty() ? new CommandResult(0, "") : docker(prepend("stop", containers), null, Duration.ofMinutes(2));
    }

    @Override
    public CommandResult kill(List<String> containers) {
        return containers.isEmpty() ? new CommandResult(0, "") : docker(prepend("kill", containers), null, SHORT);
    }

    @Override
    public CommandResult start(List<String> containers) {
        return containers.isEmpty() ? new CommandResult(0, "") : docker(prepend("start", containers), null, Duration.ofMinutes(2));
    }

    @Override
    public CommandResult pause(List<String> containers) {
        return containers.isEmpty() ? new CommandResult(0, "") : docker(prepend("pause", containers), null, SHORT);
    }

    @Override
    public CommandResult unpause(List<String> containers) {
        return containers.isEmpty() ? new CommandResult(0, "") : docker(prepend("unpause", containers), null, SHORT);
    }

    @Override
    public CommandResult runImage(String image, Map<String, String> environment, Path hostFolder, String containerFolder,
                                  List<String> arguments, Duration timeout) {
        List<String> command = new ArrayList<>(List.of("run", "--rm"));
        environment.forEach((name, value) -> {
            command.add("-e");
            command.add(name + "=" + value);
        });
        if (hostFolder != null) {
            command.add("-v");
            command.add(hostFolder.toAbsolutePath() + ":" + containerFolder);
        }
        command.add(image);
        command.addAll(arguments);
        return docker(command, null, timeout);
    }

    @Override
    public void allLogs(String container, OutputStream output) {
        system.run(List.of(docker, "logs", "--timestamps", container), null, LONG, output);
    }

    @Override
    public String logs(String container, int tail) {
        return docker(List.of("logs", "--tail", String.valueOf(tail), container), null, SHORT).output();
    }

    @Override
    public CommandResult runImage(String image, List<String> volumes, String workdir, List<String> command) {
        List<String> arguments = new ArrayList<>(List.of("run", "--rm"));
        for (String volume : volumes) {
            arguments.add("-v");
            arguments.add(volume);
        }
        arguments.add("-w");
        arguments.add(workdir);
        arguments.add(image);
        arguments.addAll(command);
        return docker(arguments, null, LONG);
    }

    @Override
    public CommandResult build(Path context, Path dockerfile, String tag) {
        return docker(List.of("build", "-f", dockerfile.toString(), "-t", tag, context.toString()), context, LONG);
    }

    @Override
    public CommandResult push(String tag) {
        return docker(List.of("push", tag), null, LONG);
    }

    private CommandResult compose(Path composeFile, List<String> profiles, List<String> arguments, Duration timeout) {
        List<String> command = new ArrayList<>(List.of("compose", "-f", composeFile.toString()));
        for (String profile : profiles) {
            command.add("--profile");
            command.add(profile);
        }
        command.addAll(arguments);
        return docker(command, composeFile.getParent(), timeout);
    }

    private CommandResult docker(List<String> arguments, Path directory, Duration timeout) {
        List<String> command = new ArrayList<>();
        command.add(docker);
        command.addAll(arguments);
        return system.run(command, directory, timeout);
    }

    private static List<String> prepend(String first, List<String> rest) {
        List<String> all = new ArrayList<>();
        all.add(first);
        all.addAll(rest);
        return all;
    }
}
