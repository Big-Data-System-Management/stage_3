package bdsm.ingestion.architecture.ports;

import java.io.IOException;
import java.util.Optional;

public interface BookSource {
    Optional<String> fetch(int bookId) throws IOException, InterruptedException;
}
