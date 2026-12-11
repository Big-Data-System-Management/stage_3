package bdsm.automation.architecture.ports;

import bdsm.automation.architecture.model.CommandResult;

import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

public interface OperatingSystem {

    String name();

    String hostName();

    CommandResult run(List<String> command, Path directory, Duration timeout);

    int run(List<String> command, Path directory, Duration timeout, OutputStream output);

    String dockerExecutable();

    Optional<String> address(String prefix);

    double cpuLoad();

    boolean isPortOpen(String host, int port, Duration timeout);
}
