package bdsm.automation.architecture.ports;

import bdsm.automation.architecture.model.Design;
import bdsm.automation.architecture.model.Role;

import java.nio.file.Path;
import java.util.Map;

public interface Workspace {

    Path repository();

    Path composeFile(Design design, Role role);

    boolean hasEnvironment(Design design);

    void writeEnvironment(Design design, Map<String, String> values);
}
