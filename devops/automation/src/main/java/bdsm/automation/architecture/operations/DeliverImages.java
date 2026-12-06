package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.ports.Containers;
import bdsm.automation.architecture.ports.Workspace;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

public class DeliverImages {

    public static final String REGISTRY = "ghcr.io/big-data-system-management/";

    private final Workspace workspace;
    private final Containers containers;
    private final Consumer<String> progress;

    public DeliverImages(Workspace workspace, Containers containers, Consumer<String> progress) {
        this.workspace = workspace;
        this.containers = containers;
        this.progress = progress;
    }

    public boolean execute(String tag, boolean push) {
        Path root = workspace.repository();
        Map<String, Path[]> images = new LinkedHashMap<>();
        images.put("stage3-worker", new Path[]{root, root.resolve("Dockerfile")});
        images.put("stage3-broker", new Path[]{root, root.resolve("devops/broker/Dockerfile")});
        images.put("stage3-gateway", new Path[]{root.resolve("devops/gateway"), root.resolve("devops/gateway/Dockerfile")});
        for (Map.Entry<String, Path[]> image : images.entrySet()) {
            String name = REGISTRY + image.getKey() + ":" + tag;
            progress.accept("Building " + name);
            CommandResult built = containers.build(image.getValue()[0], image.getValue()[1], name);
            if (!built.ok()) {
                progress.accept(built.output());
                return false;
            }
            if (push) {
                progress.accept("Pushing " + name);
                CommandResult pushed = containers.push(name);
                if (!pushed.ok()) {
                    progress.accept(pushed.output() + "Log in first with: docker login ghcr.io");
                    return false;
                }
            }
        }
        return true;
    }
}
