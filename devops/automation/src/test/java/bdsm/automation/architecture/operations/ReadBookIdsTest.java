package bdsm.automation.architecture.operations;

import bdsm.automation.architecture.model.CommandResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReadBookIdsTest {

    @Test
    void readsTheIdsListedInTheBooksImage() {
        RecordingContainers containers = new RecordingContainers();
        containers.imageResult = new CommandResult(0, "11\r\n12\n\n2701\n");

        assertEquals(List.of(11, 12, 2701), new ReadBookIds(containers).execute("ghcr.io/x/stage3-books:latest"));
        assertEquals(List.of("run ghcr.io/x/stage3-books:latest cat /books/ids.txt"), containers.calls);
    }

    @Test
    void failsWhenTheImageCannotBeRead() {
        RecordingContainers containers = new RecordingContainers();
        containers.imageResult = new CommandResult(125, "Unable to find image");

        assertThrows(IllegalStateException.class, () -> new ReadBookIds(containers).execute("ghcr.io/x/stage3-books:latest"));
    }
}
