package bdsm.search.infrastructure.adapters.broker;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IndexUpdatesTest {

    @Test
    void eachSearchInstanceHasItsOwnQueueGroup() {
        assertEquals("search-pc1-search-2", IndexUpdates.queueGroup("pc1-search-2"));
    }

    @Test
    void aMissingInstanceIdStopsTheStartBecauseEachRestartWouldLeaveAnOrphanQueue() {
        IllegalStateException missing = assertThrows(IllegalStateException.class, () -> IndexUpdates.requireInstanceId(null));
        assertThrows(IllegalStateException.class, () -> IndexUpdates.requireInstanceId(" "));

        assertEquals("INSTANCE_ID is required with INDEX_BACKEND=memory, because it names the queue of this search instance",
                missing.getMessage());
        assertEquals("pc1-search-2", IndexUpdates.requireInstanceId(" pc1-search-2 "));
    }

    @Test
    void queueGroupHasNoDotsBecauseTheBrokerUsesThemAsSeparators() {
        assertEquals("search-pc1-ulpgc-es", IndexUpdates.queueGroup("pc1.ulpgc.es"));
    }
}
