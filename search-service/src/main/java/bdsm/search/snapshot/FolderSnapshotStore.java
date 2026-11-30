package bdsm.search.snapshot;

import bdsm.common.json.Json;
import bdsm.search.replica.SnapshotStore;
import bdsm.search.repository.IndexSnapshot;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class FolderSnapshotStore implements SnapshotStore {

    private static final Pattern FILE_NAME = Pattern.compile("index-(\\d{13})-(.+)\\.json");

    private final Path directory;

    public FolderSnapshotStore(Path directory) {
        this.directory = directory;
    }

    @Override
    public void save(IndexSnapshot snapshot) throws IOException {
        Files.createDirectories(directory);
        String instance = snapshot.instance().replaceAll("[^A-Za-z0-9_-]", "-");
        String fileName = String.format(Locale.ROOT, "index-%013d-%s.json", snapshot.takenAt(), instance);
        Path temporary = directory.resolve(fileName + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
            Json.GSON.toJson(snapshot, writer);
        }
        Files.move(temporary, directory.resolve(fileName), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        deleteOlderSnapshotsOf(instance, fileName);
    }

    @Override
    public Optional<IndexSnapshot> latest() throws IOException {
        Optional<Path> newest = snapshotFiles().stream().max(Comparator.comparing(file -> file.getFileName().toString()));
        if (newest.isEmpty()) return Optional.empty();
        try (Reader reader = Files.newBufferedReader(newest.get(), StandardCharsets.UTF_8)) {
            return Optional.of(Json.GSON.fromJson(reader, IndexSnapshot.class));
        }
    }

    private void deleteOlderSnapshotsOf(String instance, String keep) throws IOException {
        for (Path file : snapshotFiles()) {
            Matcher name = FILE_NAME.matcher(file.getFileName().toString());
            if (!name.matches() || !name.group(2).equals(instance) || file.getFileName().toString().equals(keep)) continue;
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                System.err.println("[Search] Could not delete the old snapshot " + file.getFileName() + ": " + e.getMessage());
            }
        }
    }

    private List<Path> snapshotFiles() throws IOException {
        if (!Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> FILE_NAME.matcher(file.getFileName().toString()).matches()).toList();
        }
    }
}
