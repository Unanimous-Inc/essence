package dev.essence.core.selectors;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    public void everySelectorTokenIsReplaced() {
        final String[] args = {"/tp", "@a", "@s"};
        assertEquals("tp %ESSENCE_TARGET% %ESSENCE_TARGET%",
                NativeSelectors.buildTemplate(args, Arrays.asList(1, 2)));
    }

    @Test
    public void placeholdersAreFilledInOrder() {
        assertEquals("tp Steve Alex",
                NativeSelectors.applyTargets("tp %ESSENCE_TARGET% %ESSENCE_TARGET%", Arrays.asList("Steve", "Alex")));
    }

    @Test
    public void aNameContainingThePlaceholderTextIsNotExpandedAgain() {
        assertEquals("msg %ESSENCE_TARGET% Alex",
                NativeSelectors.applyTargets("msg %ESSENCE_TARGET% %ESSENCE_TARGET%", Arrays.asList("%ESSENCE_TARGET%", "Alex")));
    }

    @Test
    public void combinePairsEveryTargetOfTheFirstGroupWithEveryTargetOfTheSecond() {
        final List<List<String>> result = NativeSelectors.combine(Arrays.asList(
                Arrays.asList("Steve", "Alex"), Collections.singletonList("spawn")));

        assertEquals(2, result.size());
        assertTrue(result.contains(Arrays.asList("Steve", "spawn")));
        assertTrue(result.contains(Arrays.asList("Alex", "spawn")));
    }

    @Test
    public void combineOfASingleGroupKeepsItsOrder() {
        final List<List<String>> result = NativeSelectors.combine(Collections.singletonList(Arrays.asList("Steve", "Alex")));

        assertEquals(2, result.size());
        assertEquals(Collections.singletonList("Steve"), result.get(0));
        assertEquals(Collections.singletonList("Alex"), result.get(1));
    }

    @Test
    public void combinationCountMultipliesTheGroups() {
        assertEquals(2L, NativeSelectors.countCombinations(Collections.singletonList(Arrays.asList("Steve", "Alex"))));
        assertEquals(6L, NativeSelectors.countCombinations(Arrays.asList(
                Arrays.asList("Steve", "Alex"), Arrays.asList("a", "b", "c"))));
    }
}
