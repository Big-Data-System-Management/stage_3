package bdsm.search.infrastructure.adapters.memory;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.common.architecture.model.events.BookProcessed;
import bdsm.search.architecture.model.BookFilter;
import bdsm.search.architecture.model.BookPage;
import bdsm.search.architecture.model.FilterValues;
import bdsm.search.architecture.model.IndexSnapshot;
import bdsm.search.architecture.ports.BookRepository;
import bdsm.search.architecture.ports.ReplicatedIndex;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
import java.util.stream.Collectors;

public class InMemoryIndex implements BookRepository, ReplicatedIndex {

    private final Map<String, int[]> postings = new HashMap<>();
    private final TreeMap<Integer, BookMetadata> books = new TreeMap<>();
    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private Integer lastBook;

    @Override
    public void apply(BookProcessed book) {
        write(() -> {
            if (books.containsKey(book.bookId())) return;
            for (String term : book.terms()) {
                postings.merge(term, new int[]{book.bookId()}, (ids, added) -> withId(ids, book.bookId()));
            }
            books.put(book.bookId(), book.metadata());
            lastBook = book.bookId();
        });
    }

    @Override
    public IndexSnapshot snapshot(String instance, long takenAt) {
        return read(() -> new IndexSnapshot(instance, takenAt, lastBook, List.copyOf(books.values()), new HashMap<>(postings)));
    }

    @Override
    public void restore(IndexSnapshot snapshot) {
        write(() -> {
            snapshot.postings().forEach((term, ids) -> postings.merge(term, ids, InMemoryIndex::union));
            snapshot.books().forEach(book -> books.putIfAbsent(book.bookId(), book));
            if (lastBook == null) lastBook = snapshot.lastBook();
        });
    }

    @Override
    public int size() {
        return read(books::size);
    }

    @Override
    public Integer lastBook() {
        return read(() -> lastBook);
    }

    @Override
    public Map<String, Set<Integer>> findPostings(Set<String> terms) {
        return read(() -> {
            Map<String, Set<Integer>> result = new HashMap<>();
            for (String term : terms) {
                int[] ids = postings.get(term);
                if (ids != null) result.put(term, Arrays.stream(ids).boxed().collect(Collectors.toUnmodifiableSet()));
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

    private static int[] withId(int[] ids, int bookId) {
        int position = Arrays.binarySearch(ids, bookId);
        if (position >= 0) return ids;
        int insertAt = -position - 1;
        int[] result = new int[ids.length + 1];
        System.arraycopy(ids, 0, result, 0, insertAt);
        result[insertAt] = bookId;
        System.arraycopy(ids, insertAt, result, insertAt + 1, ids.length - insertAt);
        return result;
    }

    private static int[] union(int[] first, int[] second) {
        int[] result = new int[first.length + second.length];
        int i = 0, j = 0, size = 0;
        while (i < first.length || j < second.length) {
            int next;
            if (j == second.length || (i < first.length && first[i] < second[j])) next = first[i++];
            else if (i == first.length || second[j] < first[i]) next = second[j++];
            else {
                next = first[i++];
                j++;
            }
            result[size++] = next;
        }
        return size == result.length ? result : Arrays.copyOf(result, size);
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
