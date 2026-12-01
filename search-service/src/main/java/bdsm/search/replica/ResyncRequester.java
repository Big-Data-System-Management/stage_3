package bdsm.search.replica;

@FunctionalInterface
public interface ResyncRequester {

    void requestResync(String instanceId) throws Exception;
}
