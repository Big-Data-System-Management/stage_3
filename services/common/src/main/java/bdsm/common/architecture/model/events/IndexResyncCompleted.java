package bdsm.common.architecture.model.events;

import java.util.List;

public record IndexResyncCompleted(String node, List<String> instances) {

    public IndexResyncCompleted(List<String> instances) {
        this(null, instances);
    }
}
