package bdsm.common.architecture.model.events;

public record BookRequested(int bookId, String node) {

    public BookRequested(int bookId) {
        this(bookId, null);
    }
}