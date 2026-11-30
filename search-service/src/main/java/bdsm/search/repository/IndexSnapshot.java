package bdsm.search.repository;

import bdsm.common.model.BookMetadata;

import java.util.List;
import java.util.Map;

public record IndexSnapshot(String instance, long takenAt, Integer lastBook,
                            List<BookMetadata> books, Map<String, List<Integer>> postings) {
}
