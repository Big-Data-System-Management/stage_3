package bdsm.automation.architecture.ports;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.model.ContainerState;
import bdsm.automation.architecture.model.DockerInfo;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

public interface Containers {

    Optional<DockerInfo> info();

    CommandResult pull(Path composeFile, List<String> profiles);

    CommandResult up(Path composeFile, List<String> profiles);

    CommandResult down(Path composeFile, List<String> profiles, boolean removeVolumes);

    CommandResult runOnce(Path composeFile, List<String> profiles, String service);

    List<ContainerState> list(String namePrefix);

    Optional<String> health(String container);

    CommandResult stop(List<String> containers);

    CommandResult kill(List<String> containers);

    CommandResult start(List<String> containers);

    String logs(String container, int tail);

    CommandResult runImage(String image, List<String> volumes, String workdir, List<String> command);

    CommandResult build(Path context, Path dockerfile, String tag);

    CommandResult push(String tag);
}
