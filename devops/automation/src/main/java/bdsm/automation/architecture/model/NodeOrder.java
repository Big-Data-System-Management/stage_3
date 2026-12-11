package bdsm.automation.architecture.model;

import java.util.List;
import java.util.Map;

public record NodeOrder(Design design, Role role, Map<String, String> environment, List<String> profiles,
                        boolean pull, boolean initReplicaSet) {
}
