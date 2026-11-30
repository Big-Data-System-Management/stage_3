package bdsm.common.events;

import bdsm.common.config.Config;

public record BookDownloaded(int bookId, String path, String node) {

    public BookDownloaded(int bookId, String path) {
        this(bookId, path, Config.nodeId());
    }
}