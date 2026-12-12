package bdsm.search.architecture.model;

import bdsm.common.architecture.model.BookMetadata;

import java.util.List;
import java.util.Map;

public record IndexSnapshot(String instance, long takenAt, Integer lastBook,
                            List<BookMetadata> books, Map<String, int[]> postings) {
}
