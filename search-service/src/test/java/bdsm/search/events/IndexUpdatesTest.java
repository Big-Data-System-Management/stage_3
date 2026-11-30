package bdsm.search.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IndexUpdatesTest {

    @Test
    void eachSearchInstanceHasItsOwnQueueGroup() {
        assertEquals("search-pc1-search-2", IndexUpdates.queueGroup("pc1-search-2"));
    }

    @Test
    void queueGroupHasNoDotsBecauseTheBrokerUsesThemAsSeparators() {
        assertEquals("search-pc1-ulpgc-es", IndexUpdates.queueGroup("pc1.ulpgc.es"));
    }
}
