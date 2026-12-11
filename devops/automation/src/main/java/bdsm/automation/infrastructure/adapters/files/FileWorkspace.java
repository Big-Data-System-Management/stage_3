package bdsm.automation.infrastructure.adapters.files;

import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.Role;
import bdsm.automation.architecture.ports.Workspace;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class FileWorkspace implements Workspace {

    private final Path devops;

    public FileWorkspace(Path devops) {
        this.devops = devops.toAbsolutePath().normalize();
        if (!Files.isDirectory(this.devops.resolve("central")) || !Files.isDirectory(this.devops.resolve("replicated"))) {
            throw new IllegalArgumentException("No central and replicated folders in " + this.devops + "; pass --devops with the devops folder");
        }
    }

    public static Path locate(Path start) {
        Path current = start.toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("central")) && Files.isDirectory(current.resolve("replicated"))) return current;
            Path nested = current.resolve("devops");
            if (Files.isDirectory(nested.resolve("central"))) return nested;
            current = current.getParent();
        }
        throw new IllegalArgumentException("Could not find the devops folder from " + start + "; pass --devops");
    }

    @Override
    public Path repository() {
        return devops.getParent();
    }

    @Override
    public Path composeFile(Design design, Role role) {
        Path file = devops.resolve(design.folder()).resolve(role.composeName());
        if (!Files.exists(file)) throw new IllegalArgumentException("No compose file " + file);
        return file;
    }

    @Override
    public boolean hasEnvironment(Design design) {
        return Files.exists(environmentFile(design));
    }

    @Override
    public void writeEnvironment(Design design, Map<String, String> values) {
        List<String> lines = values.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue()).toList();
        try {
            Files.write(environmentFile(design), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path environmentFile(Design design) {
        return devops.resolve(design.folder()).resolve(".env");
    }
}
