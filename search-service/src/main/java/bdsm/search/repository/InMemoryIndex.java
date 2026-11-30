package bdsm.search.repository;

import bdsm.common.events.BookProcessed;
import bdsm.common.model.BookMetadata;
import bdsm.search.query.BookFilter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

public class InMemoryIndex implements BookRepository {

    private final Map<String, Set<Integer>> postings = new HashMap<>();
    private final TreeMap<Integer, BookMetadata> books = new TreeMap<>();
    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private Integer lastBook;

    public void apply(BookProcessed book) {
        write(() -> {
            if (books.containsKey(book.bookId())) return;
            for (String term : book.terms()) {
                postings.computeIfAbsent(term, key -> new HashSet<>()).add(book.bookId());
            }
            books.put(book.bookId(), book.metadata());
            lastBook = book.bookId();
        });
    }

    public IndexSnapshot snapshot(String instance, long takenAt) {
        return read(() -> {
            Map<String, List<Integer>> copiedPostings = new HashMap<>();
            postings.forEach((term, ids) -> copiedPostings.put(term, List.copyOf(ids)));
            return new IndexSnapshot(instance, takenAt, lastBook, List.copyOf(books.values()), copiedPostings);
        });
    }

    public void restore(IndexSnapshot snapshot) {
        write(() -> {
            snapshot.postings().forEach((term, ids) -> postings.computeIfAbsent(term, key -> new HashSet<>()).addAll(ids));
            snapshot.books().forEach(book -> books.putIfAbsent(book.bookId(), book));
            if (lastBook == null) lastBook = snapshot.lastBook();
        });
    }

    public int size() {
        return read(books::size);
    }

    public Integer lastBook() {
        return read(() -> lastBook);
    }

    @Override
    public Map<String, Set<Integer>> findPostings(Set<String> terms) {
        return read(() -> {
            Map<String, Set<Integer>> result = new HashMap<>();
            for (String term : terms) {
                Set<Integer> ids = postings.get(term);
                if (ids != null) result.put(term, Set.copyOf(ids));
            }
            return result;
        });
    }

    @Override
    public BookPage findPublished(Set<Integer> bookIds, BookFilter filter, int offset, int limit) {
        return read(() -> {
            long total = 0;
            List<BookMetadata> page = new ArrayList<>();
            for (int bookId : new TreeSet<>(bookIds)) {
                BookMetadata book = books.get(bookId);
                if (book == null || !matches(book, filter)) continue;
                if (total >= offset && page.size() < limit) page.add(book);
                total++;
            }
            return new BookPage(total, page);
        });
    }

    @Override
    public Optional<BookMetadata> findPublishedById(int bookId) {
        return read(() -> Optional.ofNullable(books.get(bookId)));
    }

    @Override
    public FilterValues findFilterValues() {
        return read(() -> new FilterValues(
                books.values().stream().map(BookMetadata::language).filter(Objects::nonNull).distinct().sorted().toList(),
                books.values().stream().map(BookMetadata::year).filter(Objects::nonNull).distinct().sorted().toList()));
    }

    private static boolean matches(BookMetadata book, BookFilter filter) {
        return (filter.author() == null || containsIgnoringCase(book.author(), filter.author()))
                && (filter.language() == null || filter.language().equals(book.language()))
                && (filter.year() == null || filter.year().equals(book.year()));
    }

    private static boolean containsIgnoringCase(String value, String part) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(part.toLowerCase(Locale.ROOT));
    }

    private <T> T read(Supplier<T> operation) {
        Lock readLock = lock.readLock();
        readLock.lock();
        try {
            return operation.get();
        } finally {
            readLock.unlock();
        }
    }

    private void write(Runnable operation) {
        Lock writeLock = lock.writeLock();
        writeLock.lock();
        try {
            operation.run();
        } finally {
            writeLock.unlock();
        }
    }
}
