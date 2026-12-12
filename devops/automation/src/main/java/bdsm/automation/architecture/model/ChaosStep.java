package bdsm.automation.architecture.model;

import java.util.List;

public record ChaosStep(String node, List<String> containers, ChaosAction action, int downSeconds, int atSecond) {

    public ChaosStep {
        containers = List.copyOf(containers);
    }
}
