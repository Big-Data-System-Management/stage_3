package bdsm.common.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ConfigTest {

    @AfterEach
    void clearNodeId() {
        System.clearProperty("NODE_ID");
    }

    @Test
    void nodeIdComesFromTheSetting() {
        System.setProperty("NODE_ID", "pc3");

        assertEquals("pc3", Config.nodeId());
    }

    @Test
    void nodeIdFallsBackToTheHostname() {
        assumeTrue(System.getenv("NODE_ID") == null);

        assertFalse(Config.nodeId().isBlank());
    }
}