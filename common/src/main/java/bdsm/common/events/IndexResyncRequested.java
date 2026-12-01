package bdsm.common.events;

import bdsm.common.config.Config;

public record IndexResyncRequested(String node, String instance) {

    public IndexResyncRequested(String instance) {
        this(Config.nodeId(), instance);
    }
}
