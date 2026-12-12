package bdsm.search.architecture.model;

import bdsm.common.architecture.model.BookMetadata;

import java.util.List;

public record BookPage(long total, List<BookMetadata> books) {

    public static final BookPage EMPTY = new BookPage(0, List.of());
}
