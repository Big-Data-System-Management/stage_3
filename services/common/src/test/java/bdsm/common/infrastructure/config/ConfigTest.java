package bdsm.common.infrastructure.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ConfigTest {

    @AfterEach
    void clearIdentity() {
        System.clearProperty("NODE_ID");
        System.clearProperty("INSTANCE_ID");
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

    @Test
    void instanceIdComesFromTheSetting() {
        System.setProperty("INSTANCE_ID", "pc1-search-2");

        assertEquals("pc1-search-2", Config.instanceId());
    }

    @Test
    void instanceIdFallsBackToTheHostname() {
        assumeTrue(System.getenv("INSTANCE_ID") == null);

        assertFalse(Config.instanceId().isBlank());
    }
}