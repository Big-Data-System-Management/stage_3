package bdsm.automation.infrastructure.adapters.system;

import bdsm.automation.architecture.model.CommandResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

public class WindowsSystem extends JvmOperatingSystem {

    private static final Path DOCKER_DESKTOP = Path.of("C:/", "Program Files", "Docker", "Docker", "resources", "bin", "docker.exe");

    @Override
    public String name() {
        return "Windows";
    }

    @Override
    public String dockerExecutable() {
        CommandResult found = run(List.of("where", "docker"), null, Duration.ofSeconds(10));
        if (found.ok()) return "docker";
        return Files.exists(DOCKER_DESKTOP) ? DOCKER_DESKTOP.toString() : "docker";
    }

    @Override
    public double cpuLoad() {
        CommandResult result = run(List.of("powershell", "-NoProfile", "-Command",
                "(Get-CimInstance Win32_Processor | Measure-Object -Property LoadPercentage -Average).Average"), null, Duration.ofSeconds(20));
        try {
            return Double.parseDouble(result.output().strip().replace(',', '.'));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
