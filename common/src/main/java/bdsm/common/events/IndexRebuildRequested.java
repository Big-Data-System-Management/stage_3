package bdsm.common.events;

import bdsm.common.config.Config;

public record IndexRebuildRequested(String node) {

    public IndexRebuildRequested() {
        this(Config.nodeId());
    }
}