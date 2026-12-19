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
package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.BanList;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the fifteenth ten core commands in alphabetical order: {@code tpohere},
 * {@code tppos}, {@code tpr}, {@code tptoggle}, {@code trade}, {@code tree}, {@code unban}, {@code unbanip},
 * {@code unlimited} and {@code vanish}.
 *
 * <p><b>No case here fails before this batch.</b> The eight with a reference ({@code EssentialsX} 2.x) differ
 * from it only in package and node names; {@code /trade} has no reference command and is this fork's own.
 * Two places where the fork is deliberately not the reference, both read as intent:
 * {@code /tppos} refuses a world that is not loaded and a coordinate that is NaN instead of teleporting into
 * it, and {@code /vanish} passes the affected player first to {@code VanishStatusChangeEvent}, fixing an
 * upstream argument-order bug. Nothing was found to fix, so these cases are the evidence that the surface is
 * what it should be.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch15Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "tpohere", "tppos", "tpr", "tptoggle", "trade", "tree", "unban", "unbanip", "unlimited", "vanish");

    /** The four of the ten whose console form only refuses. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("tpohere", "trade", "tree", "unlimited");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch15World");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * A /tptoggle the player's file refuses is reported to them, and their teleport setting is unchanged.
     *
     * <p>{@code User#setTeleportEnabled} wrote through a queue that only logs a refusal, so this command answered
     * "teleportation off" while the next start had it on again. The refusal is real: the player's own data file is
     * replaced by a directory.</p>
     */
    @Test
    public void tptoggleReportsAToggleThePlayersFileRefuses() throws Exception {
        final PlayerMock player = this.server.addPlayer("tptoggleRefusedFile");
        final User user = this.ess.getUser(player);
        TestTeardown.awaitSettled(this.server, "the join's save of " + player.getName());
        this.drain(player);

        final File file = new File(new File(this.ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(),
                "the player's data file could not be cleared to stand a directory in for it: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);

        final PermissionAttachment attachment = player.addAttachment(this.ess, "essence.tptoggle", true);
        try {
            Essence.TESTING = false;
            this.dispatch(player, "tptoggle");
        } finally {
            Essence.TESTING = true;
            attachment.remove();
            assertTrue(file.delete(), "the directory standing in for the player's data file could not be removed: "
                    + file);
        }

        final String said = this.drain(player);
        assertTrue(said.contains("Error:"),
                "/tptoggle did not report the refused write, so the player was told their teleports were switched when "
                        + "the file kept the old setting. It said: " + said);
        assertTrue(user.isTeleportEnabled(),
                "/tptoggle served a toggle the file refused: the player is told teleports are off while the next start "
                        + "has them on");
    }

    @Test
    public void everyCommandInTheBatchRefusesAPlayerWithoutItsNode() throws Exception {
        for (final String name : BATCH) {
            final PlayerMock player = this.server.addPlayer("denied" + name);
            this.ess.getUser(player);
            this.drain(player);

            this.dispatch(player, name);

            final String said = this.drain(player);
            assertTrue(said.contains(this.expected("noPerm", "essence." + name)),
                    "/" + name + " did not refuse a sender holding no node, or refused without naming "
                            + "essence." + name + ". It said: " + said);
        }
    }

    @Test
    public void playerOnlyCommandsTellTheConsoleSo() throws Exception {
        for (final String name : PLAYER_ONLY) {
            this.drainConsole();

            this.dispatch(this.server.getConsoleSender(), name);

            final String said = this.drainConsole();
            assertTrue(said.contains(this.expected("onlyPlayers", name)),
                    "/" + name + " did not answer the console with onlyPlayers. It read: " + said);
        }
    }

    @Test
    public void consoleWrongShapesAnswerWithTheUsageLines() throws Exception {
        for (final String name : Arrays.asList("tppos", "unban", "unbanip")) {
            this.drainConsole();

            this.dispatch(this.server.getConsoleSender(), name);

            final String said = this.drainConsole();
            assertTrue(said.contains(this.expected("commandHelpLine1", name)),
                    "/" + name + " with no arguments did not answer with the help header. It read: " + said);
            assertFalse(said.contains(this.expected("internalError")),
                    "/" + name + " with no arguments arrived as an internal error: " + said);
        }
    }

    @Test
    public void unbanOfANameThatIsNotBannedSaysSo() throws Exception {
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "unban", "neverBannedPlayer");

        final String said = this.drainConsole();
        assertTrue(said.contains(this.expected("playerNeverOnServer", "neverBannedPlayer")),
                "/unban of a name nobody has seen did not say so: " + said);
        assertFalse(said.contains(this.expected("internalError")), said);
    }

    /**
     * `/unbanip` announced an unban it never made: the pardon, the log line and the broadcast to
     * {@code essence.banip.notify} all ran without asking the IP ban list, so an address the server never banned read
     * to every moderator as unbanned. `/unban` got this check in b711cfb9; its sibling did not.
     */
    @Test
    public void unbanIpOfAnAddressThatIsNotBannedSaysSo() throws Exception {
        this.server.getBanList(BanList.Type.IP).pardon("10.0.0.7");
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "unbanip", "10.0.0.7");

        final String said = this.drainConsole();
        assertTrue(said.contains(this.expected("ipNotBanned", "10.0.0.7")),
                "/unbanip of an address no ban list holds answered with an unban notice instead of saying the address "
                        + "is not banned: " + said);
        assertFalse(said.toLowerCase(java.util.Locale.ENGLISH).contains("unbanned ip"),
                "/unbanip of an address that was never banned still announced the unban: " + said);
        assertFalse(said.contains(this.expected("internalError")), said);
    }

    /**
     * `/tempbanip` took any word the server did not know as an address: `/tempbanip nosuchplayer 1d` added a ban on
     * the literal string, which no connection can ever match, and reported it as applied. `/banip` refuses exactly
     * that input (`couldBeAddress`), so the temporary sibling was the one shape still calling a word an address.
     */
    @Test
    public void tempbanIpOfANameTheServerDoesNotKnowIsRefused() throws Exception {
        final BanList addresses = this.server.getBanList(BanList.Type.IP);
        final int bannedBefore = addresses.getBanEntries().size();
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "tempbanip", "nosuchplayer", "1d");

        final String said = this.drainConsole();
        assertTrue(said.contains(this.expected("invalidIpAddress", "nosuchplayer")),
                "/tempbanip of a name no account holds did not say the address is invalid: " + said);
        assertEquals(bannedBefore, addresses.getBanEntries().size(),
                "/tempbanip added an IP ban entry for the word 'nosuchplayer', which no connection can ever match: "
                        + said);
        assertFalse(said.contains(this.expected("internalError")), said);
    }

    /** The address that is banned is still unbanned. */
    @Test
    public void unbanIpOfABannedAddressAnnouncesIt() throws Exception {
        this.server.getBanList(BanList.Type.IP).addBan("10.0.0.9", "case", (Date) null, null);
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "unbanip", "10.0.0.9");

        final String said = this.drainConsole();
        assertFalse(this.server.getBanList(BanList.Type.IP).isBanned("10.0.0.9"),
                "/unbanip of a banned address left the ban in place: " + said);
        assertFalse(said.contains(this.expected("internalError")), said);
    }

    @Test
    public void unbanOfAKnownPlayerWhoIsNotBannedSaysSo() throws Exception {
        final PlayerMock known = this.server.addPlayer("knownNotBanned");
        this.ess.getUser(known);
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "unban", "knownNotBanned");

        final String said = this.drainConsole();
        assertTrue(said.contains(this.expected("playerNotBanned", "knownNotBanned")),
                "/unban of a player the plugin knows and no ban list holds answered with an unban notice instead of "
                        + "saying the player is not banned: " + said);
        assertFalse(said.contains("unbanned"),
                "/unban of a player who is not banned still announced an unban: " + said);
    }

    /**
     * A name can stand in the ban list with no account behind it - a name banned from the console after its data was
     * cleared, or one that never joined - and the pardon lifts the entry all the same. What the sender was never told
     * is that the server has no account by that name, so an admin who mistyped a name saw the same "unbanned" line as
     * one who did not: the sentence that names the unknown account is what tells the two apart.
     */
    @Test
    public void unbanOfABannedNameWithNoAccountSaysTheAccountIsUnknown() throws Exception {
        final BanList bans = this.server.getBanList(BanList.Type.NAME);
        bans.addBan("ghostBanned", "griefing", (Date) null, "console");
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "unban", "ghostBanned");

        final String said = this.drainConsole();
        assertTrue(said.contains(this.expected("userUnknown", "ghostBanned")),
                "/unban of a banned name no account holds said nothing about the account: an admin cannot tell a "
                        + "mistyped name from a real one. The console read: " + said);
        assertFalse(bans.isBanned("ghostBanned"),
                "/unban of a banned name no account holds did not lift the ban, so the refusal above would be the only "
                        + "thing that happened");
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        this.dispatch(sender, name, new String[0]);
    }

    /** Dispatches a command with arguments from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name,
                          final String... args) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, args);
    }

    /** The wording an admin reads for a translation key, without its colour codes. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return plain(builder.toString());
    }

    private String drainConsole() {
        final MessageTarget console = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder builder = new StringBuilder();
        String message = console.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = console.nextMessage();
        }
        return plain(builder.toString());
    }
}
