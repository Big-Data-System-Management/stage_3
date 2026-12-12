package bdsm.search.architecture.ports;

@FunctionalInterface
public interface ResyncRequester {

    void requestResync(String instanceId) throws Exception;
}
