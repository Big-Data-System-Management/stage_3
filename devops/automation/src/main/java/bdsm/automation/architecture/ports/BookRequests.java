package bdsm.automation.architecture.ports;

import java.util.List;

public interface BookRequests {

    void request(String brokerHost, List<Integer> bookIds, String node);
}
