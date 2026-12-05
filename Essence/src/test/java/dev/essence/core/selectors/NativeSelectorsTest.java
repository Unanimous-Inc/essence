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

    /**
     * The rewritten command is handed to Bukkit.dispatchCommand, which resolves the
     * label against the command map. A leading slash is not part of any label, so a
     * player-typed command must lose it or the dispatch silently finds nothing.
     */
    @Test
    public void playerTypedCommandLosesItsLeadingSlash() {
        final String[] args = {"/sudo", "@a", "c:hello"};
        assertEquals("sudo %ESSENCE_TARGET% c:hello", NativeSelectors.buildTemplate(args, 1));
    }

    @Test
    public void consoleCommandIsUnchanged() {
        final String[] args = {"sudo", "@a", "c:hello"};
        assertEquals("sudo %ESSENCE_TARGET% c:hello", NativeSelectors.buildTemplate(args, 1));
    }

    @Test
    public void namespacedLabelKeepsItsNamespace() {
        final String[] args = {"/essence:sudo", "@a", "c:hello"};
        assertEquals("essence:sudo %ESSENCE_TARGET% c:hello", NativeSelectors.buildTemplate(args, 1));
    }

    @Test
    public void selectorInALaterArgumentIsStillReplaced() {
        final String[] args = {"/tp", "Steve", "@s"};
        assertEquals("tp Steve %ESSENCE_TARGET%", NativeSelectors.buildTemplate(args, 2));
    }
}
