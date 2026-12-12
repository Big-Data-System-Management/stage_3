package bdsm.common.architecture.model.events;

import bdsm.common.architecture.model.BookMetadata;

import java.util.List;

public record BookProcessed(int bookId, String node, BookMetadata metadata, List<String> terms) {
}
