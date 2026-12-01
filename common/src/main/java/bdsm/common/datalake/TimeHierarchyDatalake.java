package bdsm.common.datalake;

import bdsm.common.model.Book;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

import static bdsm.common.datalake.TimeHierarchyScanner.BODY_SUFFIX;
import static bdsm.common.datalake.TimeHierarchyScanner.HEADER_SUFFIX;

public class TimeHierarchyDatalake implements Datalake {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH");

    private final Path root;
    private final TimeHierarchyScanner scanner;
    private final BookIndex index;
    private final TimeHierarchyIndexSynchronizer synchronizer;

    public TimeHierarchyDatalake(Path root) throws IOException {
        this.root = root;
        this.scanner = new TimeHierarchyScanner(root);
        this.index = new BookIndex();
        this.synchronizer = new TimeHierarchyIndexSynchronizer(scanner, index);
        synchronizer.rebuild();
    }

    public Path root() {
        return root;
    }

    public void scan() throws IOException {
        synchronizer.refreshAll();
    }

    @Override
    public String store(Book book) throws IOException {
        LocalDateTime now = LocalDateTime.now();
        Path directory = root.resolve(now.format(DATE)).resolve(now.format(HOUR));
        Files.createDirectories(directory);
        writeAtomically(directory.resolve(book.id() + HEADER_SUFFIX), book.header());
        writeAtomically(directory.resolve(book.id() + BODY_SUFFIX), book.body());
        return scanner.relative(directory);
    }

    @Override
    public Optional<String> locate(int bookId) throws IOException {
        Optional<String> indexed = locateIndexed(bookId);
        if (indexed.isPresent()) return indexed;
        synchronizer.refreshRecent();
        return locateIndexed(bookId);
    }

    @Override
    public Book read(String location, int bookId) throws IOException {
        return readFrom(scanner.resolve(location), bookId);
    }

    @Override
    public SortedMap<Integer, String> locations() throws IOException {
        synchronizer.refreshAll();
        SortedMap<Integer, String> locations = new TreeMap<>();
        for (int bookId : index.completeIds()) index.completeEntry(bookId).ifPresent(entry -> locations.put(bookId, entry.folder()));
        return locations;
    }

    public SortedSet<Integer> bookIds() {
        return new TreeSet<>(index.completeIds());
    }

    public Optional<Path> directory(int bookId) {
        return index.completeEntry(bookId).map(entry -> scanner.resolve(entry.folder()));
    }

    public static Book readFrom(Path directory, int bookId) throws IOException {
        String header = Files.readString(directory.resolve(bookId + HEADER_SUFFIX));
        String body = Files.readString(directory.resolve(bookId + BODY_SUFFIX));
        return new Book(bookId, header, body);
    }

    private Optional<String> locateIndexed(int bookId) {
        Optional<BookEntry> entry = index.completeEntry(bookId);
        if (entry.isEmpty()) return Optional.empty();
        String folder = entry.get().folder();
        if (scanner.hasCompleteBook(folder, bookId)) return Optional.of(folder);
        index.discard(entry.get());
        return Optional.empty();
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
