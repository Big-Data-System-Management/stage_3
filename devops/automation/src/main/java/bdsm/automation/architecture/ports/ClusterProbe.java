package bdsm.automation.architecture.ports;

import java.util.OptionalLong;

public interface ClusterProbe {

    OptionalLong readyBooks(String instanceUrl);

    OptionalLong storedBooks(String ingestionUrl);

    int bookStatus(String instanceUrl, int bookId);

    OptionalLong total(String instanceUrl, String query);
}
