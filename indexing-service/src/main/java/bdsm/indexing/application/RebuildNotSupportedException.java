package bdsm.indexing.application;

public class RebuildNotSupportedException extends RuntimeException {

    public RebuildNotSupportedException(String message) {
        super(message);
    }
}
