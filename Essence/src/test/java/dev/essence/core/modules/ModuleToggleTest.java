/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.modules;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.bossbar.BossBars;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what a module toggle does to a running plugin: a disabled module's command is refused and never loaded, its
 * listener stops hearing events, its repeating task stops ticking, and {@code /essence reload} turns each of them
 * back on when the module is enabled again.
 *
 * <p>One plugin load for the whole class, because enabling Essence builds every store and permission; each case
 * edits {@code config.yml} the way an operator would and restores the shipped file afterwards.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleToggleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadPluginOnce() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("modules");
        this.shippedConfig = readConfigFile();
    }

    @AfterAll
    public void unloadPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @AfterEach
    public void restoreConfig() {
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void aDisabledModulesCommandIsRefusedUntilTheModuleIsTurnedBackOn() {
        writeModule("homes", false);
        this.ess.reload();

        assertTrue(this.ess.getSettings().isCommandDisabled("home"),
                "a disabled module's command must be in the disabled set the help list and tab completion read");
        final PlayerMock player = this.server.addPlayer("module_command");
        this.ess.getUser(player);
        drain(player);

        this.server.dispatchCommand(player, "home");
        final String refusal = player.nextMessage();
        assertNotNull(refusal, "a player running the command of a disabled module is told why");
        assertTrue(refusal.contains("home") && refusal.contains("disabled"),
                "the refusal should name the command and say it is disabled, got [" + refusal + "]");
        assertFalse(this.ess.getCommandMap().containsKey("home"),
                "the disabled module's command class was loaded instead of refused");
        assertTrue(this.ess.onTabComplete(player, this.server.getPluginCommand("home"), "home", new String[0]).isEmpty(),
                "a disabled module's command is still offered by tab completion");
        assertFalse(this.ess.getSettings().isCommandDisabled("warp"), "an unrelated module stayed enabled");

        this.ess.reload();
        assertTrue(this.ess.getSettings().isCommandDisabled("home"), "a second reload turned the module back on");

        writeModule("homes", true);
        this.ess.reload();
        assertFalse(this.ess.getSettings().isCommandDisabled("home"), "turning the module on did not re-enable /home");
        drain(player);
        this.server.dispatchCommand(player, "home");
        assertTrue(this.ess.getCommandMap().containsKey("home"),
                "after turning homes back on, /home should reach the command instead of the refusal");
    }

    @Test
    public void aDisabledModulesListenerStopsHearingEventsAndReturnsOnReload() {
        final BossBars bars = this.ess.getBossBars();
        bars.set("modulebar", "Hello", "", "blue", "solid");
        final PlayerMock before = this.server.addPlayer("module_before");
        assertTrue(liveBar("modulebar").getPlayers().contains(before),
                "precondition: with the bossbar module on, a joining player is shown the bar");
        bars.remove("modulebar");
        before.disconnect();

        writeModule("bossbar", false);
        this.ess.reload();

        bars.set("modulebar", "Hello", "", "blue", "solid");
        final PlayerMock off = this.server.addPlayer("module_off");
        assertFalse(liveBar("modulebar").getPlayers().contains(off),
                "the bossbar join listener still fired while the bossbar module was disabled");
        bars.remove("modulebar");
        off.disconnect();

        writeModule("bossbar", true);
        this.ess.reload();

        bars.set("modulebar", "Hello", "", "blue", "solid");
        final PlayerMock on = this.server.addPlayer("module_on");
        assertTrue(liveBar("modulebar").getPlayers().contains(on),
                "turning the bossbar module back on did not register its join listener again");
        bars.remove("modulebar");
        on.disconnect();
    }

    @Test
    public void aDisabledModulesTaskDoesNotRunAndRestartsOnReload() {
        writeModule("bossbar", false);
        this.ess.reload();

        final PlayerMock viewer = this.server.addPlayer("module_task");
        final BossBars bars = this.ess.getBossBars();
        bars.set("moduletask", "Hello", "rainbow", "purple", "solid");
        final String stopped = liveBar("moduletask").getTitle();
        this.server.getScheduler().performTicks(4);
        assertEquals(stopped, liveBar("moduletask").getTitle(),
                "the bossbar rainbow task re-titled a bar while the bossbar module was disabled");
        bars.remove("moduletask");

        writeModule("bossbar", true);
        this.ess.reload();

        bars.set("moduletask", "Hello", "rainbow", "purple", "solid");
        final String running = liveBar("moduletask").getTitle();
        this.server.getScheduler().performTicks(4);
        assertNotEquals(running, liveBar("moduletask").getTitle(),
                "turning the bossbar module back on did not restart its rainbow task");
        bars.remove("moduletask");
        viewer.disconnect();
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = player.nextMessage();
        }
        return said.toString();
    }

    @SuppressWarnings("unchecked")
    private static BossBar liveBar(final String id) {
        try {
            final Class<?> bridge = Class.forName("dev.essence.core.bossbar.BossBarBridge");
            final Field field = bridge.getDeclaredField("BARS");
            field.setAccessible(true);
            final Map<String, BossBar> bars = (Map<String, BossBar>) field.get(null);
            return bars.get(id);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("cannot read the live boss bars", ex);
        }
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    /** Writes one module's switch into the config.yml the reload re-reads, the way an operator would. */
    private void writeModule(final String id, final boolean enabled) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + id + ".enabled", enabled);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }
}
