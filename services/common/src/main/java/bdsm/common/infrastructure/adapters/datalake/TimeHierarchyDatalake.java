package bdsm.common.infrastructure.adapters.datalake;

import bdsm.common.architecture.model.Book;
import bdsm.common.architecture.ports.Datalake;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;

import static bdsm.common.infrastructure.adapters.datalake.TimeHierarchyScanner.BODY_SUFFIX;
import static bdsm.common.infrastructure.adapters.datalake.TimeHierarchyScanner.HEADER_SUFFIX;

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
        Path directory = scanner.resolve(location);
        String header = Files.readString(directory.resolve(bookId + HEADER_SUFFIX));
        String body = Files.readString(directory.resolve(bookId + BODY_SUFFIX));
        return new Book(bookId, header, body);
    }

    @Override
    public SortedMap<Integer, String> locations() throws IOException {
        synchronizer.refreshAll();
        SortedMap<Integer, String> locations = new TreeMap<>();
        for (int bookId : index.completeIds()) index.completeEntry(bookId).ifPresent(entry -> locations.put(bookId, entry.folder()));
        return locations;
    }

    @Override
    public void checkAvailable() throws IOException {
        Files.createDirectories(root);
        if (!Files.isWritable(root)) throw new IOException("Datalake folder " + root.toAbsolutePath() + " is not writable");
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
