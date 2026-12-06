package dev.essence.core.bossbar;

import dev.essence.core.Essence;
import org.bukkit.ChatColor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BossBarsTest {
    private Essence ess;
    private BossBars bars;

    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        bars = ess.getBossBars();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void aBarIsStoredAndFoundByAnyCase() {
        bars.set("welcome", "Welcome to the server", "fire", "blue", "solid");

        final BossBars.Bar bar = bars.get("WELCOME");
        assertNotNull(bar);
        assertEquals("welcome", bar.getId());
        assertEquals("Welcome to the server", bar.getText());
        assertEquals("fire", bar.getGradient());
        assertEquals("blue", bar.getColour());
        assertEquals(1, bars.list().size());
    }

    @Test
    public void barsSurviveAReload() {
        bars.set("welcome", "Hello", "rainbow", "blue", "segmented_10");

        bars.reloadConfig();

        final BossBars.Bar bar = bars.get("welcome");
        assertNotNull(bar);
        assertEquals("rainbow", bar.getGradient());
        assertEquals("segmented_10", bar.getStyle());
    }

    @Test
    public void removingDeletesTheBarForGood() {
        bars.set("welcome", "Hello", "", "purple", "solid");

        assertTrue(bars.remove("welcome"));
        assertFalse(bars.remove("welcome"), "removing twice must report nothing to remove");
        assertNull(bars.get("welcome"));

        bars.reloadConfig();
        assertNull(bars.get("welcome"), "the removed bar came back from disk");
    }

    @Test
    public void theTitleCarriesTheGradient() {
        bars.set("welcome", "Hello", "fire", "purple", "solid");

        final String title = bars.title(bars.get("welcome"));

        assertEquals("Hello", title.replaceAll(String.valueOf(ChatColor.COLOR_CHAR) + "[0-9a-fx]", ""));
    }

    @Test
    public void aRainbowBarMovesOverTime() {
        bars.set("welcome", "Hello", "rainbow", "purple", "solid");
        final String before = bars.title(bars.get("welcome"));

        bars.tickRainbow();

        assertNotEquals(before, bars.title(bars.get("welcome")));
    }
}
