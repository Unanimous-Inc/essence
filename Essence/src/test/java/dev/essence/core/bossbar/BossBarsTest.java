package dev.essence.core.bossbar;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.commands.Commandbossbar;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.ChatColor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the boss bars the store keeps across reloads and restarts.
 *
 * <p>{@code BossBars#remove} clears the key as {@code bossbars.yml} spells it, not a lowercased path that resolves to
 * a virtual node, so the removal cases write a hand-edited file and read it back from disk as well as driving
 * {@code /bossbar remove} and checking the sentence the sender gets.</p>
 */
public class BossBarsTest {
    private ServerMock server;
    private Essence ess;
    private BossBars bars;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        bars = ess.getBossBars();
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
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
    public void removingDeletesTheBarForGood() throws IOException {
        bars.set("welcome", "Hello", "", "purple", "solid");

        assertTrue(bars.remove("welcome"));
        assertFalse(bars.remove("welcome"), "removing twice must report nothing to remove");
        assertNull(bars.get("welcome"));

        final String written = this.readBarsYml();
        assertFalse(written.contains("welcome:"),
                "a bar whose key is already lowercase was removed from the store but left in bossbars.yml: the removal has to keep the ordinary spelling working, so a rewrite that only finds a key the file spells differently turns this red; file was: " + written);

        bars.reloadConfig();
        assertNull(bars.get("welcome"), "the removed bar came back from disk");
    }

    /**
     * The bar is spelled {@code Welcome:} in {@code bossbars.yml}, the casing a hand-edited file carries because
     * {@code BossBars#set} stores the lowercased key. The removal is read back from the file and through a reload, and
     * the sender is checked against both sentences: a removal that clears nothing has to answer the not-found
     * sentence rather than report a bar gone.
     */
    @Test
    public void removingAMixedCaseBarClearsTheConfiguredKey() throws Exception {
        this.writeBarsYml("Welcome");
        bars.reloadConfig();
        assertNotNull(bars.get("welcome"),
                "bossbars.yml did not load its 'Welcome' bar, so the removal below proves nothing");

        this.runBossbar("remove", "welcome");

        assertNull(bars.get("welcome"),
                "the configured 'Welcome' bar is still in the store after /bossbar remove: if BossBars#remove still drops only the lowercased map entry, the bar the command was asked to remove is left in place");
        final String removed = this.collectConsoleMessages();
        assertTrue(removed.contains(this.expected("bossbarRemoved", "welcome")),
                "the sender was not told the bar was removed: if Commandbossbar stopped sending bossbarRemoved after a real removal, there is no way to tell success from a silent failure; messages were: " + removed);

        final String written = this.readBarsYml();
        assertFalse(written.contains("Welcome:"),
                "/bossbar remove reported success while bossbars.yml still declares the bar, so it comes back in front of every player on the next restart: the removal has to clear the key as the file spells it, not removeProperty(\"bars.\" + barKey) on the lowercased path; file was: " + written);
        bars.reloadConfig();
        assertNull(bars.get("welcome"),
                "the removed bar came back after a reload, which is what a restart does: if BossBars#remove still clears the lowercased path, the configured node survives; file was: " + written);
    }

    @Test
    public void removingAnUnknownBarReportsNothingToRemove() throws IOException {
        this.writeBarsYml("Welcome");
        bars.reloadConfig();
        assertNotNull(bars.get("welcome"),
                "bossbars.yml did not load its 'Welcome' bar, so the bar the refusal below must leave alone is missing");

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.runBossbar("remove", "sidebar"));

        assertEquals("bossbarUnknown", refused.getTlKey(),
                "/bossbar remove for a name with no bar did not answer bossbarUnknown: if Commandbossbar stopped turning a false removal into the not-found sentence, a mistyped name answers bossbarRemoved and the admin believes a bar is gone");
        assertEquals(1, bars.list().size(),
                "/bossbar remove dropped a bar it was not asked to remove: a refused removal has to leave the store exactly as it found it");
        assertTrue(this.readBarsYml().contains("Welcome:"),
                "/bossbar remove rewrote bossbars.yml for a name that matched nothing: the file is the store a restart reads, so a refused removal must not touch it; file was: " + this.readBarsYml());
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

    // ---------------------------------------------------------------- helpers

    /** Runs {@code /bossbar <args>} as the console and leaves its messages for {@link #collectConsoleMessages()}. */
    private void runBossbar(final String... args) throws Exception {
        final Commandbossbar command = new Commandbossbar();
        command.setEssence(ess);
        command.run(server, new CommandSource(ess, server.getConsoleSender()), command.getName(), args);
    }

    /** The wording an admin reads for a translation key, rendered the way the sender renders it. */
    private String expected(final String key, final Object... args) {
        return ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args));
    }

    private String collectConsoleMessages() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        final StringBuilder builder = new StringBuilder();
        String message = target.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = target.nextMessage();
        }
        return builder.toString();
    }

    /**
     * Writes one bar into {@code bossbars.yml} by hand, under the given key spelling, and leaves the store to be
     * reloaded by the caller. A hand-edited file is the only way a bar key keeps its capitals: {@code BossBars#set}
     * stores the lowercased key. The write queue is drained first, because a save still in flight would otherwise land
     * on top of this file or make the reload's {@code load()} abort.
     *
     * @param key the id to store the bar under, spelled exactly as the file should carry it
     */
    private void writeBarsYml(final String key) throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = new File(ess.getDataFolder(), "bossbars.yml");
        final String yaml = "bars:\n"
            + "  " + key + ":\n"
            + "    text: Hello\n"
            + "    gradient: ''\n"
            + "    colour: purple\n"
            + "    style: solid\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    /** Reads {@code bossbars.yml} back from disk once the store's queued writes have run. */
    private String readBarsYml() throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = new File(ess.getDataFolder(), "bossbars.yml");
        final StringBuilder builder = new StringBuilder();
        for (final String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }
}
