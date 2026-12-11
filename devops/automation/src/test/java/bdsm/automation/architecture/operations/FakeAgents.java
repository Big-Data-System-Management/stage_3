package bdsm.automation.architecture.operations;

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
import bdsm.automation.architecture.ports.Agents;

import java.nio.file.Path;
import java.util.List;

class FakeAgents implements Agents {

    List<Integer> ids = List.of();

    @Override
    public NodeInfo info(Node node) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommandResult deploy(Node node, NodeOrder order) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommandResult stop(Node node, Design design, Role role, boolean removeData) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommandResult stopContainers(Node node, List<String> containers) {
        throw new UnsupportedOperationException();
    }

    @Override
    public CommandResult startContainers(Node node, List<String> containers) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<ContainerState> containers(Node node) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<Check> check(Node node, String gatewayAddress, int gatewayPort, List<String> peers) {
        throw new UnsupportedOperationException();
    }

    @Override
    public String logs(Node node, String container, int tail) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void allLogs(Node node, String container, Path file) {
        throw new UnsupportedOperationException();
    }

    @Override
    public LoadOutcome load(Node node, LoadOrder order) {
        throw new UnsupportedOperationException();
    }

    @Override
    public ChaosOutcome chaos(Node node, ChaosOrder order) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<Integer> bookIds(Node node, String booksImage) {
        return ids;
    }
}
