package bdsm.search.architecture.ports;

@FunctionalInterface
public interface QueueMonitor {

    boolean isEmpty() throws Exception;
}
