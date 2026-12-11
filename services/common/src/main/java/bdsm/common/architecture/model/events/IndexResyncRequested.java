package bdsm.common.architecture.model.events;

public record IndexResyncRequested(String node, String instance) {

    public IndexResyncRequested(String instance) {
        this(null, instance);
    }
}
