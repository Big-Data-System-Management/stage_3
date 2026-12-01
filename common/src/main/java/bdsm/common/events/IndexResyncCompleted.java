package bdsm.common.events;

import bdsm.common.config.Config;

import java.util.List;

public record IndexResyncCompleted(String node, List<String> instances) {

    public IndexResyncCompleted(List<String> instances) {
        this(Config.nodeId(), instances);
    }
}
