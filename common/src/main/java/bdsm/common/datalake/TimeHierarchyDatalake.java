package bdsm.common.datalake;

import bdsm.common.model.Book;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

public class TimeHierarchyDatalake implements Datalake {

    private static final String HEADER_SUFFIX = ".header.txt";
    private static final String BODY_SUFFIX = ".body.txt";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH");

    private final Path root;
    private final Map<Integer, String> bookLocations = new ConcurrentHashMap<>();

    public TimeHierarchyDatalake(Path root) throws IOException {
        this.root = root;
        scan();
    }

    public Path root() {
        return root;
    }

    public void scan() throws IOException {
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(BODY_SUFFIX))
                    .forEach(this::register);
        }
    }

    @Override
    public String store(Book book) throws IOException {
        LocalDateTime now = LocalDateTime.now();
        Path directory = root.resolve(now.format(DATE)).resolve(now.format(HOUR));
        Files.createDirectories(directory);
        writeAtomically(directory.resolve(book.id() + HEADER_SUFFIX), book.header());
        writeAtomically(directory.resolve(book.id() + BODY_SUFFIX), book.body());
        String location = relative(directory);
        bookLocations.put(book.id(), location);
        return location;
    }

    @Override
    public Optional<String> locate(int bookId) throws IOException {
        if (!bookLocations.containsKey(bookId)) scan();
        return Optional.ofNullable(bookLocations.get(bookId));
    }

    @Override
    public Book read(String location, int bookId) throws IOException {
        return readFrom(root.resolve(location), bookId);
    }

    @Override
    public SortedMap<Integer, String> locations() throws IOException {
        scan();
        return new TreeMap<>(bookLocations);
    }

    public SortedSet<Integer> bookIds() {
        return new TreeSet<>(bookLocations.keySet());
    }

    public Optional<Path> directory(int bookId) {
        return Optional.ofNullable(bookLocations.get(bookId)).map(root::resolve);
    }

    public static Book readFrom(Path directory, int bookId) throws IOException {
        String header = Files.readString(directory.resolve(bookId + HEADER_SUFFIX));
        String body = Files.readString(directory.resolve(bookId + BODY_SUFFIX));
        return new Book(bookId, header, body);
    }

    private void register(Path bodyFile) {
        String name = bodyFile.getFileName().toString();
        try {
            bookLocations.put(Integer.parseInt(name.substring(0, name.length() - BODY_SUFFIX.length())), relative(bodyFile.getParent()));
        } catch (NumberFormatException ignored) {
        }
    }

    private String relative(Path directory) {
        return root.relativize(directory).toString().replace('\\', '/');
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}