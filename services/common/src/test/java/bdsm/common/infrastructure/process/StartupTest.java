package bdsm.common.infrastructure.process;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StartupTest {

    @Test
    void aFailedStartupExitsWithCodeOne() {
        List<Integer> codes = new ArrayList<>();

        Startup.run("Test", () -> {
            throw new IllegalStateException("no primary");
        }, codes::add);

        assertEquals(List.of(1), codes);
    }

    @Test
    void aSuccessfulStartupDoesNotExit() {
        List<Integer> codes = new ArrayList<>();
        boolean[] started = {false};

        Startup.run("Test", () -> started[0] = true, codes::add);

        assertTrue(started[0]);
        assertTrue(codes.isEmpty());
    }
}
