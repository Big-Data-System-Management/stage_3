package bdsm.indexing.architecture.ports;

public class RebuildNotSupportedException extends RuntimeException {

    public RebuildNotSupportedException(String message) {
        super(message);
    }
}
