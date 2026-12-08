package bdsm.automation.architecture.ports;

import java.nio.file.Path;
import java.util.Optional;

public interface Results {

    Path folder(String name);

    Path file(String folder, String file);

    void write(String folder, String file, String content);

    Optional<String> read(String folder, String file);

    void delete(String folder, String file);
}
