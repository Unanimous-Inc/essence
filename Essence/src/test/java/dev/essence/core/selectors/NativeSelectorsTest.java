package dev.essence.core.selectors;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class NativeSelectorsTest {

    @Test
    public void testGetKind() {
        assertEquals("a", NativeSelectors.getKind("@a"));
        assertEquals("r", NativeSelectors.getKind("@R[limit=1]"));
        assertEquals("p", NativeSelectors.getKind("@p[distance=..8]"));
        assertEquals("s", NativeSelectors.getKind("@s"));
        assertNull(NativeSelectors.getKind("player"));
        assertNull(NativeSelectors.getKind("@e"));
        assertNull(NativeSelectors.getKind("@"));
    }

    @Test
    public void testGetLabel() {
        assertEquals("home", NativeSelectors.getLabel("/home"));
        assertEquals("essencegui", NativeSelectors.getLabel("ESSENCEGUI"));
        assertEquals("essence", NativeSelectors.getLabel("/essence"));
    }
}
