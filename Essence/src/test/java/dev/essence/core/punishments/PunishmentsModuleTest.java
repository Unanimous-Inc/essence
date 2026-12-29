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
package dev.essence.core.punishments;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.PermissionAttachment;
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
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the punishment history: a ban or a warning records an entry in {@code punishments.yml}, the history lists the
 * entries a viewer may read and hides another staff member's without the all-history node, a template is saved,
 * listed and applied only after the confirming word, the module switch stops recording, and a refused store write is
 * answered as a refusal.
 *
 * <p>One plugin load for the class; each case clears {@code punishments.yml} and restores the shipped config.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PunishmentsModuleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readConfigFile();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        final File file = storeFile();
        if (file.isDirectory()) {
            file.delete();
        }
        try {
            Files.deleteIfExists(storeFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear punishments.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void aBanIsRecordedInTheHistory() throws Exception {
        final PlayerMock staff = addPlayer("punish_staff_one", "essence.ban", "essence.punishments",
                "essence.punishments.view", "essence.punishments.view.others");
        final PlayerMock target = addPlayer("punish_target_one");

        Essence.TESTING = false;
        try {
            dispatch(staff, "ban " + target.getName() + " griefing");
            final String out = dispatchForOutput(staff, "punishments " + target.getName());
            assertTrue(out.contains("BAN"), "the ban was not recorded in the history: " + out);
            assertTrue(out.contains("griefing"), "the history entry does not carry the reason: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aWarningIsRecordedAndCarriesItsReason() throws Exception {
        final PlayerMock staff = addPlayer("punish_staff_two", "essence.warn", "essence.punishments",
                "essence.punishments.view", "essence.punishments.view.others");
        final PlayerMock target = addPlayer("punish_target_two");

        Essence.TESTING = false;
        try {
            dispatch(staff, "warn " + target.getName() + " spamming");
            final String out = dispatchForOutput(staff, "punishments " + target.getName());
            assertTrue(out.contains("WARN"), "the warning was not recorded in the history: " + out);
            assertTrue(out.contains("spamming"), "the history entry does not carry the reason: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anotherStaffMembersEntryNeedsTheAllPermission() throws Exception {
        final PlayerMock author = addPlayer("punish_staff_three", "essence.warn");
        final PlayerMock reader = addPlayer("punish_reader_three", "essence.punishments", "essence.punishments.view",
                "essence.punishments.view.others");
        final PlayerMock target = addPlayer("punish_target_three");

        Essence.TESTING = false;
        try {
            dispatch(author, "warn " + target.getName() + " hidden-reason");
            final String out = dispatchForOutput(reader, "punishments " + target.getName());
            assertFalse(out.contains("hidden-reason"),
                    "an entry recorded by another staff member was shown without the all-history node: " + out);
            assertTrue(out.contains("hidden"), "the reader was not told that entries are hidden: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aStatusNodeShowsOnlyTheRowsOfThatStatus() throws Exception {
        final PlayerMock staff = addPlayer("punish_status_expired", "essence.punishments",
                "essence.punishments.view.expired", "essence.punishments.view.others");
        final PlayerMock target = addPlayer("punish_status_target");
        recordHistory(staff, target);

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(staff, "punishments " + target.getName());
            assertTrue(out.contains("expired-entry"),
                    "a holder of essence.punishments.view.expired did not see the expired entry: " + out);
            assertFalse(out.contains("permanent-entry"),
                    "a holder of only the expired node saw a permanent entry: " + out);
            assertFalse(out.contains("running-entry"),
                    "a holder of only the expired node saw an entry still in force: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theBaseViewNodeStillShowsEveryStatus() throws Exception {
        final PlayerMock staff = addPlayer("punish_status_all", "essence.punishments",
                "essence.punishments.view", "essence.punishments.view.others");
        final PlayerMock target = addPlayer("punish_status_target_all");
        recordHistory(staff, target);

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(staff, "punishments " + target.getName());
            assertTrue(out.contains("permanent-entry") && out.contains("running-entry")
                            && out.contains("expired-entry"),
                    "the base view node no longer shows every status: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aTemplateIsSavedListedAndAppliedOnlyAfterConfirmation() throws Exception {
        final PlayerMock admin = addPlayer("punish_admin_four", "essence.punishments", "essence.punishments.admin",
                "essence.punishments.view", "essence.punishments.view.others");
        final PlayerMock target = addPlayer("punish_target_four");

        Essence.TESTING = false;
        try {
            dispatch(admin, "punishments template add grief BAN - breaking the rules");
            final String list = dispatchForOutput(admin, "punishments template list");
            assertTrue(list.contains("grief"), "the saved template is not listed: " + list);

            final String refused = dispatchForOutput(admin, "punishments template apply grief " + target.getName());
            assertTrue(refused.contains("confirm"),
                    "applying a template without the confirming word was not refused: " + refused);
            assertTrue(target.isOnline(), "the target was punished before the confirmation");

            dispatch(admin, "punishments template apply grief " + target.getName() + " confirm");
            assertFalse(target.isOnline(), "the confirmed template did not punish the target");
            final String out = dispatchForOutput(admin, "punishments " + target.getName());
            assertTrue(out.contains("BAN"), "the applied template was not recorded in the history: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchStopsRecording() throws Exception {
        final PlayerMock staff = addPlayer("punish_staff_five", "essence.warn");
        final PlayerMock target = addPlayer("punish_target_five");
        writeConfigBoolean("modules.punishments.enabled", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            dispatch(staff, "warn " + target.getName() + " while-off");
            final ConfigurationSection entries = entriesSection();
            assertTrue(entries == null || entries.getKeys(false).isEmpty(),
                    "the history was written while the punishments module was switched off");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWriteIsAnsweredWithTheRefusal() throws Exception {
        final File file = storeFile();
        if (file.exists()) {
            assertTrue(file.delete(), "the fixture could not clear punishments.yml");
        }
        assertTrue(file.mkdir(), "the fixture could not stand a directory where punishments.yml goes");

        try {
            final IllegalStateException refused = assertThrows(IllegalStateException.class,
                    () -> this.ess.getPunishments().addTemplate(
                            new PunishmentTemplate("grief", PunishmentType.BAN, "breaking the rules", 0L)),
                    "the store served a template the file refused to keep");
            assertTrue(refused.getMessage() != null && refused.getMessage().contains("punishments.yml"),
                    "the refusal does not name the file it could not write: " + refused.getMessage());
            assertFalse(this.ess.getPunishments().templates().containsKey("grief"),
                    "a refused write still left the template in the templates the store serves");
        } finally {
            file.delete();
        }
    }

    private void recordHistory(final PlayerMock staff, final PlayerMock target) {
        final long now = System.currentTimeMillis();
        final UUID staffId = staff.getUniqueId();
        this.ess.getPunishments().record(PunishmentType.BAN, staffId, staff.getName(),
                target.getUniqueId(), target.getName(), "permanent-entry", 0L);
        this.ess.getPunishments().record(PunishmentType.TEMP_BAN, staffId, staff.getName(),
                target.getUniqueId(), target.getName(), "running-entry", now + 600000L);
        this.ess.getPunishments().record(PunishmentType.TEMP_BAN, staffId, staff.getName(),
                target.getUniqueId(), target.getName(), "expired-entry", now - 60000L);
    }

    private PlayerMock addPlayer(final String name, final String... nodes) throws Exception {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
        return player;
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private String dispatchForOutput(final PlayerMock player, final String command) {
        drain(player);
        this.server.dispatchCommand(player, command);
        return drain(player);
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    private File storeFile() {
        return new File(this.ess.getDataFolder(), "punishments.yml");
    }

    private ConfigurationSection entriesSection() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(storeFile());
        return config.getConfigurationSection("punishments.entries");
    }

    private void writeConfigBoolean(final String path, final boolean value) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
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
}
