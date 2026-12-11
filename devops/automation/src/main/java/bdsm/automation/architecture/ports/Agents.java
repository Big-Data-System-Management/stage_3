package bdsm.automation.architecture.ports;

import bdsm.automation.architecture.model.ChaosOrder;
import bdsm.automation.architecture.model.ChaosOutcome;
import bdsm.automation.architecture.model.Check;
import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.ContainerState;
import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.LoadOrder;
import bdsm.automation.architecture.model.LoadOutcome;
import bdsm.automation.architecture.model.Node;
import bdsm.automation.architecture.model.NodeInfo;
import bdsm.automation.architecture.model.NodeOrder;
import bdsm.automation.architecture.model.Role;

import java.nio.file.Path;
import java.util.List;

public interface Agents {

    NodeInfo info(Node node);

    CommandResult deploy(Node node, NodeOrder order);

    CommandResult stop(Node node, Design design, Role role, boolean removeData);

    CommandResult stopContainers(Node node, List<String> containers);

    CommandResult startContainers(Node node, List<String> containers);

    List<ContainerState> containers(Node node);

    List<Check> check(Node node, String gatewayAddress, int gatewayPort, List<String> peers);

    String logs(Node node, String container, int tail);

    void allLogs(Node node, String container, Path file);

    LoadOutcome load(Node node, LoadOrder order);

    ChaosOutcome chaos(Node node, ChaosOrder order);

    List<Integer> bookIds(Node node, String booksImage);
}
