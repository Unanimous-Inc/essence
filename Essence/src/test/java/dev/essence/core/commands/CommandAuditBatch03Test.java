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
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the third ten core commands in alphabetical order: {@code clearinventory},
 * {@code clearinventoryconfirmtoggle}, {@code compass}, {@code condense}, {@code createkit},
 * {@code customtext}, {@code delhome}, {@code deljail}, {@code delkit} and {@code delwarp}.
 *
 * <p>Two of these were accepting a wrong argument silently rather than answering with the usage line, and
 * one was accepting a delay that is not a duration:</p>
 *
 * <ul>
 *   <li>{@code /clearinventory * stone abc} ignored the amount it could not parse and cleared every
 *       stone in the inventory, so the player lost items they meant to keep and nothing said why.</li>
 *   <li>{@code /clearinventory * notanitem} resolved no item, cleared nothing, and said nothing at all.</li>
 *   <li>{@code /createkit welcome -5} stored a kit whose delay is a negative number of seconds.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch03Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "clearinventory", "clearinventoryconfirmtoggle", "compass", "condense", "createkit", "customtext",
            "delhome", "deljail", "delkit", "delwarp");

    /** The four of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList(
            "clearinventoryconfirmtoggle", "compass", "condense", "createkit");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch03World");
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
    public void consoleWrongShapesAnswerWithTheUsageLines() throws Exception {
        for (final String name : Arrays.asList("clearinventory", "delhome", "deljail", "delwarp")) {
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
    public void clearinventoryRefusesAnAmountThatDoesNotParse() {
        final PlayerMock player = this.server.addPlayer("clearAmount");
        final User user = this.ess.getUser(player);
        player.getInventory().addItem(new ItemStack(Material.STONE, 16));

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.asPermitted(player, () -> this.command("clearinventory").run(this.server, user,
                        "clearinventory", new String[]{"*", "stone", "abc"}),
                        "essence.clearinventory.all"),
                "/clearinventory * stone abc ignored the amount it could not parse and cleared every stone: "
                        + "an amount that is not a number is a wrong-argument shape");

        assertEquals("", thrown.getMessage());
        assertEquals(16, this.countStone(player),
                "an invocation that was refused for its amount must not have cleared anything");
    }

    @Test
    public void clearinventoryRefusesAnItemItCannotResolve() {
        final PlayerMock player = this.server.addPlayer("clearItem");
        final User user = this.ess.getUser(player);
        player.getInventory().addItem(new ItemStack(Material.STONE, 16));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.asPermitted(player, () -> this.command("clearinventory").run(this.server, user,
                        "clearinventory", new String[]{"*", "notanitem"}),
                        "essence.clearinventory.all"),
                "/clearinventory * notanitem resolved no item, cleared nothing and said nothing");

        assertEquals(this.expected("unknownItemInList", "notanitem", "clear"), plain(thrown.getMessage()));
        assertEquals(16, this.countStone(player), "a refused item list must not have cleared anything");
    }

    @Test
    public void createkitRefusesADelayThatIsNotADuration() {
        final PlayerMock player = this.server.addPlayer("kitDelay");
        final User user = this.ess.getUser(player);

        for (final String delay : Arrays.asList("-5", "abc", "99999999999999999999")) {
            assertThrows(Exception.class,
                    () -> this.command("createkit").run(this.server, user, "createkit",
                            new String[]{"auditKitDelay", delay}),
                    "/createkit accepted the delay " + delay + " instead of answering with the usage line");
            assertFalse(this.ess.getKits().getKitKeys().contains("auditkitdelay"),
                    "/createkit stored a kit whose delay is not a duration: " + delay);
        }
    }

    /**
     * Runs the body with {@code Essence.TESTING} off and exactly these nodes granted to the player, so a case
     * that turns on a node sees the node and nothing else.
     */
    private void asPermitted(final PlayerMock player, final PermittedRun body, final String... nodes) throws Exception {
        final org.bukkit.permissions.PermissionAttachment[] attachments =
                new org.bukkit.permissions.PermissionAttachment[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            attachments[i] = player.addAttachment(this.ess, nodes[i], true);
        }
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = testing;
            for (final org.bukkit.permissions.PermissionAttachment attachment : attachments) {
                attachment.remove();
            }
        }
    }

    /** A command body that is allowed to throw, so a permission-gated case can be driven from a lambda. */
    private interface PermittedRun {
        void run() throws Exception;
    }

    /** How much stone the player is holding, in total over every slot of the main inventory. */
    private int countStone(final PlayerMock player) {
        int total = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == Material.STONE) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    @Test
    public void createkitRefusesToReplaceAKitThatExistsUnderAnotherSpelling() {
        final PlayerMock sender = this.server.addPlayer("createkitSpelledSender");
        final User user = this.ess.getUser(sender);
        this.ess.getKits().addKit("mykit", java.util.Collections.singletonList("stone 1"), 10L);
        try {
            final Object before = this.ess.getKits().getKit("mykit").get("items");

            final TranslatableException refused = assertThrows(TranslatableException.class,
                    () -> this.command("createkit").run(this.server, user, "createkit",
                            new String[]{"MyKit", "60"}),
                    "/createkit MyKit over an existing mykit wrote its own items over that kit: Kits#getKit "
                            + "normalises the separators in the name but does not lowercase it, while Kits#addKit "
                            + "lowercases before writing, so a collision asked for in the sender's own spelling finds "
                            + "no kit and the write finds one");

            assertEquals(this.expected("kitAlreadyExists", "MyKit"), plain(refused.getMessage()));
            assertEquals(before, this.ess.getKits().getKit("mykit").get("items"),
                    "the refused /createkit rewrote the kit's items anyway");
        } finally {
            this.ess.getKits().removeKitIfPresent("mykit");
        }
    }

    @Test
    public void createkitRefusesToReplaceAKitThatAlreadyExists() {
        final PlayerMock sender = this.server.addPlayer("createkitTakenSender");
        final User user = this.ess.getUser(sender);
        this.ess.getKits().addKit("taken", java.util.Collections.singletonList("stone 1"), 10L);
        try {
            final Object before = this.ess.getKits().getKit("taken").get("items");

            final TranslatableException refused = assertThrows(TranslatableException.class,
                    () -> this.command("createkit").run(this.server, user, "createkit",
                            new String[]{"taken", "60"}),
                    "/createkit over an existing kit wrote its own items over the old ones and answered "
                            + "createdKit, so a typo in a name destroyed a kit nobody asked to touch");

            assertEquals(this.expected("kitAlreadyExists", "taken"), plain(refused.getMessage()));
            assertEquals(before, this.ess.getKits().getKit("taken").get("items"),
                    "the refused /createkit rewrote the kit's items anyway");
        } finally {
            this.ess.getKits().removeKitIfPresent("taken");
        }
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

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /**
     * The text without its colour codes. A refusal arrives wrapped by whichever key carried it
     * ({@code errorWithMessage} prefixes "Error:"), so the codes land in different places for the same
     * sentence and a comparison of the raw strings compares formatting, not wording.
     */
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
