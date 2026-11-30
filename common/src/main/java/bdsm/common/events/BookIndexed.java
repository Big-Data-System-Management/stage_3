package bdsm.common.events;

import bdsm.common.config.Config;

public record BookIndexed(int bookId, String node) {

    public BookIndexed(int bookId) {
        this(bookId, Config.nodeId());
    }
}