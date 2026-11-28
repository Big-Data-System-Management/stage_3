package bdsm.common.events;

import bdsm.common.model.BookMetadata;

import java.util.List;

public record BookProcessed(int bookId, String node, BookMetadata metadata, List<String> terms) {
}
