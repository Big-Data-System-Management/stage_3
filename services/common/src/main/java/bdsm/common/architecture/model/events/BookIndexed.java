package bdsm.common.architecture.model.events;

public record BookIndexed(int bookId, String node) {

    public BookIndexed(int bookId) {
        this(bookId, null);
    }
}