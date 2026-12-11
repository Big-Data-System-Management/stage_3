package bdsm.search.architecture.ports;

import bdsm.common.architecture.model.BookMetadata;
import bdsm.search.architecture.model.BookFilter;
import bdsm.search.architecture.model.BookPage;
import bdsm.search.architecture.model.FilterValues;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface BookRepository {

    Map<String, Set<Integer>> findPostings(Set<String> terms);

    BookPage findPublished(Set<Integer> bookIds, BookFilter filter, int offset, int limit);

    Optional<BookMetadata> findPublishedById(int bookId);

    FilterValues findFilterValues();
}
