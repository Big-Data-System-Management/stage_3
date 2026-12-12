package bdsm.automation.architecture.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SuiteStepsTest {

    @Test
    void splitsOnSpacesAndKeepsQuotedText() {
        assertEquals(List.of("load", "--run-id", "central-u8", "--notes", "4 workers, 2 clients"),
                SuiteSteps.split("load  --run-id central-u8 --notes \"4 workers, 2 clients\""));
    }

    @Test
    void rejectsAnUnclosedQuote() {
        assertThrows(IllegalArgumentException.class, () -> SuiteSteps.split("load --notes \"open"));
    }
}
