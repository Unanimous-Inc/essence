package dev.essence.core.bossbar;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.ChatColor;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The live side of the boss bars: which players are looking at which bar, and what
 * reaches them when a bar is created, changed, removed or reloaded. One plugin load for
 * the whole class — a load per test exhausts the CI worker.
 */
public class BossBarPlayersTest {

    private static final String S = String.valueOf(ChatColor.COLOR_CHAR);

    private static ServerMock server;
    private static Essence ess;
    private static BossBars bars;

    @BeforeAll
    public static void loadPluginOnce() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        bars = ess.getBossBars();
    }

    @AfterAll
    public static void unloadPlugin() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @BeforeEach
    public void resetState() {
        for (final BossBars.Bar bar : bars.list()) {
            bars.remove(bar.getId());
        }
        for (final PlayerMock player : new ArrayList<>(server.getOnlinePlayers())) {
            player.disconnect();
        }
    }

    @Test
    public void everyOnlinePlayerSeesANewBar() {
        final PlayerMock alex = server.addPlayer("Alex");
        final PlayerMock steve = server.addPlayer("Steve");

        bars.set("welcome", "Hello", "", "blue", "solid");

        final BossBar live = liveBar("welcome");
        assertNotNull(live);
        assertEquals(2, live.getPlayers().size());
        assertTrue(live.getPlayers().contains(alex));
        assertTrue(live.getPlayers().contains(steve));
        assertEquals("Hello", live.getTitle());
        assertEquals(BarColor.BLUE, live.getColor());
        assertEquals(BarStyle.SOLID, live.getStyle());
    }

    @Test
    public void everyPlayerSeesEveryBarExactlyOnce() {
        final PlayerMock alex = server.addPlayer("Alex");
        final PlayerMock steve = server.addPlayer("Steve");

        bars.set("welcome", "Hello", "", "blue", "solid");
        bars.set("rules", "Read the rules", "", "red", "solid");

        assertEquals(2, liveBars().size());
        for (final String id : new String[] {"welcome", "rules"}) {
            final BossBar live = liveBar(id);
            assertEquals(2, live.getPlayers().size(), id + " should be in front of both players");
            assertTrue(live.getPlayers().contains(alex));
            assertTrue(live.getPlayers().contains(steve));
        }
    }

    @Test
    public void aJoiningPlayerGetsEveryBarThatAlreadyExists() {
        final PlayerMock alex = server.addPlayer("Alex");
        bars.set("welcome", "Hello", "", "blue", "solid");
        bars.set("rules", "Read the rules", "", "red", "solid");
        assertEquals(1, liveBar("welcome").getPlayers().size());

        final PlayerMock steve = server.addPlayer("Steve");

        assertEquals(2, liveBar("welcome").getPlayers().size(), "the join listener missed a bar");
        assertEquals(2, liveBar("rules").getPlayers().size(), "the join listener missed a bar");
        assertTrue(liveBar("welcome").getPlayers().contains(alex));
        assertTrue(liveBar("welcome").getPlayers().contains(steve));
    }

    @Test
    public void showingABarTwiceDoesNotDuplicateTheViewer() {
        final PlayerMock alex = server.addPlayer("Alex");
        bars.set("welcome", "Hello", "", "blue", "solid");

        bars.show(alex);
        bars.show(alex);

        assertEquals(1, liveBar("welcome").getPlayers().size());
    }

    @Test
    public void updatingABarReusesTheLiveBar() {
        final PlayerMock alex = server.addPlayer("Alex");
        bars.set("welcome", "Hello", "", "blue", "solid");
        final BossBar first = liveBar("welcome");

        bars.set("welcome", "Goodbye", "", "red", "segmented_10");
        final BossBar second = liveBar("welcome");

        assertSame(first, second, "an update must re-title the bar players already have");
        assertEquals(1, liveBars().size());
        assertEquals("Goodbye", second.getTitle());
        assertEquals(BarColor.RED, second.getColor());
        assertEquals(BarStyle.SEGMENTED_10, second.getStyle());
        assertEquals(1, second.getPlayers().size());
    }

    @Test
    public void removingABarTakesItOffEveryScreenAndLeavesTheOthersAlone() {
        final PlayerMock alex = server.addPlayer("Alex");
        final PlayerMock steve = server.addPlayer("Steve");
        bars.set("welcome", "Hello", "", "blue", "solid");
        bars.set("rules", "Read the rules", "", "red", "solid");
        final BossBar welcome = liveBar("welcome");

        assertTrue(bars.remove("welcome"));

        assertNull(liveBar("welcome"), "the removed bar is still live");
        assertTrue(welcome.getPlayers().isEmpty(), "the removed bar kept its viewers");
        final BossBar rules = liveBar("rules");
        assertEquals(2, rules.getPlayers().size(), "removing one bar cost another its viewers");
        assertTrue(rules.getPlayers().contains(alex));
        assertTrue(rules.getPlayers().contains(steve));
    }

    @Test
    public void aPlayerWithNoBarsOnlineStillGetsTheNextOne() {
        final PlayerMock alex = server.addPlayer("Alex");
        bars.set("welcome", "Hello", "", "blue", "solid");
        bars.remove("welcome");

        bars.set("welcome", "Back again", "", "green", "solid");

        final BossBar live = liveBar("welcome");
        assertNotNull(live);
        assertEquals(1, live.getPlayers().size(), "a re-created bar must reach a player who saw the old one");
        assertTrue(live.getPlayers().contains(alex));
    }

    @Test
    public void anEmptyMessageIsRefusedInsteadOfStoredForReloadToDrop() {
        server.addPlayer("Alex");

        assertThrows(IllegalArgumentException.class, () -> bars.set("blank", "", "", "purple", "solid"));
        assertThrows(IllegalArgumentException.class, () -> bars.set("blank", "   ", "", "purple", "solid"));

        assertNull(bars.get("blank"), "a bar with no text was stored, and reload would drop it");
        assertNull(liveBar("blank"), "a bar with no text reached a player");

        bars.reloadConfig();

        assertNull(bars.get("blank"));
    }

    @Test
    public void aMessageLongerThanTheLimitIsTrimmed() {
        final StringBuilder longText = new StringBuilder();
        for (int i = 0; i < BossBarText.MAX_LENGTH + 50; i++) {
            longText.append('a');
        }

        bars.set("long", longText.toString(), "", "purple", "solid");

        assertEquals(BossBarText.MAX_LENGTH, bars.get("long").getText().length());
        assertEquals(BossBarText.MAX_LENGTH, liveBar("long").getTitle().length());
    }

    @Test
    public void typedColourCodesNeverReachTheBar() {
        bars.set("coloured", S + "cHello", "", "purple", "solid");

        assertEquals("Hello", bars.get("coloured").getText());
        assertEquals("Hello", liveBar("coloured").getTitle());
        assertFalse(liveBar("coloured").getTitle().contains(S));
    }

    @Test
    public void anUnknownColourOrStyleIsRefusedAtSetTimeButAHandEditedFileStillFallsBack() {
        assertThrows(IllegalArgumentException.class, () -> bars.set("odd", "Hi", "", "chartreuse", "solid"));
        assertThrows(IllegalArgumentException.class, () -> bars.set("odd", "Hi", "", "purple", "segmented_99"));

        assertNull(bars.get("odd"), "a bar the renderer cannot honour was written to bossbars.yml");
        assertNull(liveBar("odd"));

        writeBossBars("bars:\n"
                + "  legacy:\n"
                + "    text: From the file\n"
                + "    colour: chartreuse\n"
                + "    style: segmented_99\n");
        bars.reloadConfig();

        final BossBars.Bar legacy = bars.get("legacy");
        assertNotNull(legacy, "a hand-edited bar was not loaded");
        assertEquals("chartreuse", legacy.getColour(), "a hand-edited file keeps what it says");
        assertEquals(BarColor.PURPLE, liveBar("legacy").getColor(), "an unknown colour from the file is not honoured");
        assertEquals(BarStyle.SOLID, liveBar("legacy").getStyle(), "an unknown style from the file is not honoured");
    }

    @Test
    public void aReloadLeavesOneLiveBarPerDefinitionWithEveryViewer() {
        final PlayerMock alex = server.addPlayer("Alex");
        final PlayerMock steve = server.addPlayer("Steve");
        bars.set("welcome", "Hello", "", "blue", "solid");
        bars.set("rules", "Read the rules", "", "red", "solid");

        bars.reloadConfig();

        assertEquals(2, liveBars().size(), "a reload duplicated the live bars");
        for (final String id : new String[] {"welcome", "rules"}) {
            assertEquals(2, liveBar(id).getPlayers().size(), id + " lost a viewer on reload");
        }
        assertEquals("Hello", liveBar("welcome").getTitle());
        assertTrue(liveBar("welcome").getPlayers().contains(alex));
        assertTrue(liveBar("welcome").getPlayers().contains(steve));
    }

    @Test
    public void theScheduledTaskMovesARainbowBarAndLeavesAPlainOneAlone() {
        server.addPlayer("Alex");
        bars.set("moving", "Hello", "rainbow", "purple", "solid");
        bars.set("still", "Still", "", "purple", "solid");
        final String rainbowBefore = liveBar("moving").getTitle();
        final String plainBefore = liveBar("still").getTitle();

        server.getScheduler().performTicks(4);

        assertNotEquals(rainbowBefore, liveBar("moving").getTitle(), "the rainbow task did not re-title");
        assertEquals(plainBefore, liveBar("still").getTitle(), "a bar without a rainbow was re-titled");
    }

    @Test
    public void theScheduledTaskSurvivesAVeryLongBar() {
        server.addPlayer("Alex");
        final StringBuilder longText = new StringBuilder();
        for (int i = 0; i < BossBarText.MAX_LENGTH + 50; i++) {
            longText.append('b');
        }
        bars.set("long", longText.toString(), "rainbow", "purple", "solid");

        server.getScheduler().performTicks(4);

        assertEquals(BossBarText.MAX_LENGTH, plain(liveBar("long").getTitle()).length());
    }

    @Test
    public void colourAndStyleNamesAreCheckedWhateverTheCase() {
        assertTrue(BossBars.isColour("blue"));
        assertTrue(BossBars.isColour("BLUE"));
        assertTrue(BossBars.isColour(" purple "));
        assertFalse(BossBars.isColour("chartreuse"));
        assertFalse(BossBars.isColour(null));

        assertTrue(BossBars.isStyle("solid"));
        assertTrue(BossBars.isStyle("SEGMENTED_10"));
        assertFalse(BossBars.isStyle("segmented_99"));
        assertFalse(BossBars.isStyle(null));

        assertTrue(BossBars.colours().contains("purple"));
        assertTrue(BossBars.styles().contains("segmented_10"));
    }

    private static void writeBossBars(final String yaml) {
        try {
            final File file = new File(ess.getDataFolder(), "bossbars.yml");
            Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException e) {
            throw new AssertionError("cannot write bossbars.yml", e);
        }
    }

    private static BossBar liveBar(final String id) {
        return liveBars().get(id);
    }

    private static String plain(final String rendered) {
        return rendered.replaceAll(S + "[0-9a-fx]", "");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, BossBar> liveBars() {
        try {
            final Field field = BossBarBridge.class.getDeclaredField("BARS");
            field.setAccessible(true);
            return (Map<String, BossBar>) field.get(null);
        } catch (final ReflectiveOperationException e) {
            throw new AssertionError("cannot read the live boss bars", e);
        }
    }
}
