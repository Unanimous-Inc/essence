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
import dev.essence.legacy.api.TranslatableException;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the ninth ten core commands in alphabetical order: {@code nick},
 * {@code nuke}, {@code pay}, {@code payconfirmtoggle}, {@code paytoggle}, {@code ping},
 * {@code playtime}, {@code potion}, {@code powertool} and {@code powertoollist}.
 *
 * <p>Two cases fail before this batch:</p>
 *
 * <ul>
 *   <li>{@code /nick <player> <nick>} from a sender without {@code essence.nick.others} renamed the
 *       sender to the first argument, so the sender was renamed to the player's name and the player was
 *       left alone.</li>
 *   <li>{@code /playtime <player>} from a sender without {@code essence.playtime.others} reported the
 *       sender's own playtime instead of refusing the name.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch09Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "nick", "nuke", "pay", "payconfirmtoggle", "paytoggle", "ping", "playtime", "potion",
            "powertool", "powertoollist");

    /** The four of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList(
            "pay", "payconfirmtoggle", "potion", "powertoollist");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch09World");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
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
    public void nickRefusesATargetTheSenderCannotRename() {
        final PlayerMock sender = this.server.addPlayer("nickSender");
        final PlayerMock target = this.server.addPlayer("nickTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("nick").run(this.server, user, "nick", new String[]{"nickTarget", "renamed"}),
                "/nick <player> <nick> from a sender without essence.nick.others renamed the sender to the "
                        + "player's name instead of refusing the target");

        assertEquals(this.expected("noPerm", "essence.nick.others"), plain(thrown.getMessage()));
        assertEquals("nickSender", sender.getName(), "a refused /nick must not rename the sender");
    }

    /**
     * A rename the target's file refuses is reported to the sender with the reason, and the target keeps their name.
     *
     * <p>{@code User#setNickname} wrote through a queue that only logs a refusal, so this command answered as though
     * the player had been renamed while the next start had the old name back. The refusal is real rather than stubbed:
     * the target's own data file is replaced by a directory.</p>
     */
    @Test
    public void nickReportsARenameTheTargetsFileRefuses() throws Exception {
        final PlayerMock sender = this.server.addPlayer("nickWriteSender");
        final PlayerMock target = this.server.addPlayer("nickWriteTarget");
        final User senderUser = this.ess.getUser(sender);
        final User targetUser = this.ess.getUser(target);
        this.drain(sender);

        final File file = new File(new File(this.ess.getDataFolder(), "userdata"),
                targetUser.getConfigUUID() + ".yml");
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(),
                "the target's data file could not be cleared to stand a directory in for it: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);

        final PermissionAttachment attachment = sender.addAttachment(this.ess, "essence.nick.others", true);
        try {
            Essence.TESTING = false;
            final TranslatableException refused = assertThrows(TranslatableException.class,
                    () -> this.command("nick").run(this.server, senderUser, "nick",
                            new String[]{"nickWriteTarget", "renamed"}),
                    "/nick answered as though it had renamed a player whose file refused the write");
            assertEquals("errorWithMessage", refused.getTlKey(),
                    "the sender was refused without being told which write failed: " + plain(refused.getMessage()));
        } finally {
            Essence.TESTING = true;
            attachment.remove();
            assertTrue(file.delete(),
                    "the directory standing in for the target's data file could not be removed: " + file);
        }

        assertNull(targetUser.getNickname(),
                "the rename the file refused is served by the store: /nick said it failed and the player is wearing "
                        + "a name the next start will not have");
    }

    @Test
    public void playtimeRefusesATargetTheSenderCannotLookAt() {
        final PlayerMock sender = this.server.addPlayer("playtimeSender");
        final PlayerMock target = this.server.addPlayer("playtimeTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("playtime").run(this.server, user, "playtime",
                        new String[]{"playtimeTarget"}),
                "/playtime <player> from a sender without essence.playtime.others reported the sender's own "
                        + "playtime instead of refusing the name");

        assertEquals(this.expected("noPerm", "essence.playtime.others"), plain(thrown.getMessage()));
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, new String[0]);
    }

    /** A command instance wired to the loaded plugin, without going through the dispatcher. */
    private EssenceCommand command(final String name) {
        try {
            final Class<?> type = Class.forName(EssenceCommand.class.getPackage().getName() + ".Command" + name);
            final EssenceCommand command = (EssenceCommand) type.getDeclaredConstructor().newInstance();
            command.setEssence(this.ess);
            return command;
        } catch (final ReflectiveOperationException ex) {
            throw new IllegalStateException("no command class for /" + name, ex);
        }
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
