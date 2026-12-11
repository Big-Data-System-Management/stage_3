package bdsm.automation.infrastructure.adapters.files;

import bdsm.automation.architecture.ports.Results;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

public class FileResults implements Results {

    private final Path base;

    public FileResults(Path base) {
        this.base = base.toAbsolutePath().normalize();
    }

    @Override
    public Path folder(String name) {
        Path folder = resolve(name);
        try {
            return Files.createDirectories(folder);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create " + folder, e);
        }
    }

    @Override
    public Path file(String folder, String file) {
        return folder(folder).resolve(checked(file));
    }

    @Override
    public void write(String folder, String file, String content) {
        Path path = file(folder, file);
        try {
            Files.writeString(path, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write " + path, e);
        }
    }

    @Override
    public Optional<String> read(String folder, String file) {
        Path path = resolve(folder).resolve(checked(file));
        try {
            return Files.exists(path) ? Optional.of(Files.readString(path, StandardCharsets.UTF_8)) : Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + path, e);
        }
    }

    @Override
    public void delete(String folder, String file) {
        Path path = resolve(folder).resolve(checked(file));
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete " + path, e);
        }
    }

    private Path resolve(String name) {
        Path folder = base.resolve(checked(name)).normalize();
        if (!folder.startsWith(base)) throw new IllegalArgumentException("Folder outside the results: " + name);
        return folder;
    }

    private static String checked(String name) {
        if (!name.matches("[A-Za-z0-9._-]+") || name.contains("..")) throw new IllegalArgumentException("Invalid file name: " + name);
        return name;
    }
}
