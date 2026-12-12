package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.ContainerState;
import bdsm.automation.architecture.model.DockerInfo;
import bdsm.automation.architecture.ports.Containers;

import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

class RecordingContainers implements Containers {

    final List<String> calls = new ArrayList<>();
    final List<ContainerState> containers = new ArrayList<>();
    CommandResult imageResult = new CommandResult(0, "");

    @Override
    public Optional<DockerInfo> info() {
        return Optional.empty();
    }

    @Override
    public CommandResult pull(Path composeFile, List<String> profiles) {
        return record("pull", profiles);
    }

    @Override
    public CommandResult up(Path composeFile, List<String> profiles) {
        return record("up", profiles);
    }

    @Override
    public CommandResult down(Path composeFile, List<String> profiles, boolean removeVolumes) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommandResult runOnce(Path composeFile, List<String> profiles, String service) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<ContainerState> list(String namePrefix) {
        return containers.stream().filter(container -> container.name().startsWith(namePrefix)).toList();
    }

    @Override
    public Optional<String> health(String container) {
        return Optional.empty();
    }

    @Override
    public CommandResult stop(List<String> containers) {
        return record("stop", containers);
    }

    @Override
    public CommandResult kill(List<String> containers) {
        return record("kill", containers);
    }

    @Override
    public CommandResult start(List<String> containers) {
        return record("start", containers);
    }

    @Override
    public CommandResult pause(List<String> containers) {
        return record("pause", containers);
    }

    @Override
    public CommandResult unpause(List<String> containers) {
        return record("unpause", containers);
    }

    @Override
    public CommandResult runImage(String image, Map<String, String> environment, Path hostFolder, String containerFolder,
                                  List<String> arguments, Duration timeout) {
        calls.add("run " + image + " " + String.join(" ", arguments));
        return imageResult;
    }

    @Override
    public String logs(String container, int tail) {
        return "";
    }

    @Override
    public void allLogs(String container, OutputStream output) {
    }

    @Override
    public CommandResult runImage(String image, List<String> volumes, String workdir, List<String> command) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommandResult build(Path context, Path dockerfile, String tag) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommandResult push(String tag) {
        throw new UnsupportedOperationException();
    }

    private CommandResult record(String action, List<String> containers) {
        calls.add(action + " " + String.join(" ", containers));
        return new CommandResult(0, "");
    }
}
