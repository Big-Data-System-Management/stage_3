package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.ports.Results;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

class MemoryResults implements Results {

    final Map<String, String> files = new HashMap<>();

    @Override
    public Path folder(String name) {
        return Path.of(name);
    }

    @Override
    public Path file(String folder, String file) {
        return Path.of(folder, file);
    }

    @Override
    public void write(String folder, String file, String content) {
        files.put(folder + "/" + file, content);
    }

    @Override
    public Optional<String> read(String folder, String file) {
        return Optional.ofNullable(files.get(folder + "/" + file));
    }

    @Override
    public void delete(String folder, String file) {
        files.remove(folder + "/" + file);
    }
}
