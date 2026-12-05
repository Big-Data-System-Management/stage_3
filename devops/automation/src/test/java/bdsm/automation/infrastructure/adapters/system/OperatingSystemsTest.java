package bdsm.automation.infrastructure.adapters.system;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OperatingSystemsTest {

    @Test
    void choosesTheAdapterFromTheSystemName() {
        assertEquals("Windows", OperatingSystems.forName("Windows 11").name());
        assertEquals("Linux", OperatingSystems.forName("Linux").name());
        assertThrows(IllegalStateException.class, () -> OperatingSystems.forName("Mac OS X"));
    }
}
