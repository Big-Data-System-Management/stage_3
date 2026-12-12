package bdsm.common.architecture.model.events;

public record IndexRebuildRequested(String node) {

    public IndexRebuildRequested() {
        this(null);
    }
}