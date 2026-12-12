package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.Workspace;

import java.util.ArrayList;
import java.util.List;

public class BuildProject {

    public static final String MAVEN_IMAGE = "maven:3.9.9-eclipse-temurin-17";
    private static final String CACHE_VOLUME = "stage3-maven-cache:/root/.m2";

    private final Workspace workspace;
    private final Containers containers;

    public BuildProject(Workspace workspace, Containers containers) {
        this.workspace = workspace;
        this.containers = containers;
    }

    public CommandResult execute(boolean skipTests) {
        List<String> command = new ArrayList<>(List.of("mvn", "-B", "package"));
        if (skipTests) command.add("-DskipTests");
        return containers.runImage(MAVEN_IMAGE, List.of(workspace.repository() + ":/src", CACHE_VOLUME), "/src", command);
    }
}
