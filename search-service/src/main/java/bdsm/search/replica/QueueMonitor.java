package bdsm.search.replica;

@FunctionalInterface
public interface QueueMonitor {

    boolean isEmpty() throws Exception;
}
