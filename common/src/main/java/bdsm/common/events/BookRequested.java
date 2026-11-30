package bdsm.common.events;

import bdsm.common.config.Config;

public record BookRequested(int bookId, String node) {

    public BookRequested(int bookId) {
        this(bookId, Config.nodeId());
    }
}