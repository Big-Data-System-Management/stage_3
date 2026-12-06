package bdsm.common.architecture.model.events;

public record BookDownloaded(int bookId, String path, String node) {

    public BookDownloaded(int bookId, String path) {
        this(bookId, path, null);
    }
}