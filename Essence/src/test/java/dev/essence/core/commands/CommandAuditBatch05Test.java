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
import org.bukkit.permissions.PermissionAttachment;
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
 * Audits the command surface of the fifth ten core commands in alphabetical order: {@code fireball},
 * {@code firework}, {@code fly}, {@code gamemode}, {@code gc}, {@code getpos}, {@code give}, {@code god},
 * {@code grindstone} and {@code hat}.
 *
 * <p>Four cases failed before this batch, and all four are the same defect in different clothes: an
 * argument that was wrong was not refused, it was silently replaced or silently ignored.</p>
 *
 * <ul>
 *   <li>{@code /gamemode creative bob extra} from the console fell past both argument branches and
 *       returned without a word.</li>
 *   <li>{@code /firework power -5} handed a negative power to Bukkit, whose refusal arrived as an
 *       internal error rather than as the format message.</li>
 *   <li>{@code /firework fire -5} fired nothing and said nothing.</li>
 *   <li>{@code /fireball fireball abc} flew at the default speed instead of answering with the usage
 *       line.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch05Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "fireball", "firework", "fly", "gamemode", "gc", "getpos", "give", "god", "grindstone", "hat");

    /** The four of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("fireball", "firework", "grindstone", "hat");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch05World");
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
    public void gamemodeRefusesAModeAndAPlayerAndMore() throws Exception {
        final PlayerMock target = this.server.addPlayer("gamemodeTarget");
        this.ess.getUser(target);

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("gamemode").run(this.server, this.console(), "gamemode",
                        new String[]{"creative", "gamemodeTarget", "extra"}),
                "/gamemode creative <player> extra returned without a word: the console path has a branch "
                        + "for one argument and one for two, and nothing for anything longer");

        assertEquals("", thrown.getMessage());
    }

    @Test
    public void fireworkRefusesANegativePowerWithTheFormatMessage() {
        final PlayerMock player = this.server.addPlayer("fireworkPower");
        final User user = this.ess.getUser(player);
        player.getInventory().setItemInMainHand(new ItemStack(Material.FIREWORK_ROCKET));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("firework").run(this.server, user, "firework",
                        new String[]{"power", "-5"}),
                "/firework power -5 handed a negative power to Bukkit, which refuses it with an "
                        + "IllegalArgumentException the sender reads as an internal error");

        assertEquals(this.expected("invalidFireworkFormat", "-5", "power"), plain(thrown.getMessage()));
    }

    @Test
    public void fireworkRefusesANumberOfRocketsBelowOne() {
        final PlayerMock player = this.server.addPlayer("fireworkAmount");
        final User user = this.ess.getUser(player);
        player.getInventory().setItemInMainHand(new ItemStack(Material.FIREWORK_ROCKET));

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.asPermitted(player, () -> this.command("firework").run(this.server, user,
                        "firework", new String[]{"fire", "-5"}), "essence.firework.fire"),
                "/firework fire -5 fired no rockets and said nothing");

        assertEquals("", thrown.getMessage());
    }

    @Test
    public void fireballRefusesASpeedThatDoesNotParse() {
        final PlayerMock player = this.server.addPlayer("fireballSpeed");
        final User user = this.ess.getUser(player);

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.asPermitted(player, () -> this.command("fireball").run(this.server, user,
                        "fireball", new String[]{"fireball", "abc"}), "essence.fireball.fireball"),
                "/fireball fireball abc replaced the speed with the default in silence, so the ball flew at "
                        + "a speed nobody typed");

        assertEquals("", thrown.getMessage());
    }

    /**
     * A typed zero is the amount the sender asked for, and zero is not an amount {@code /give} hands out: the
     * amount branch only applied a number above zero and everything else fell through to the configured default
     * stack, so {@code /give Steve stone 0} gave one stone out of a request for none.
     */
    @Test
    public void giveRefusesAZeroAmountInsteadOfHandingOutADefaultStack() {
        final PlayerMock target = this.server.addPlayer("giveZeroTarget");
        this.ess.getUser(target);
        this.drainConsole();

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("give").run(this.server, this.console(), "give",
                        new String[]{"giveZeroTarget", "stone", "0"}),
                "/give <player> stone 0 handed out a default stack instead of refusing the zero that was typed");

        assertEquals("", thrown.getMessage(), "a refused amount answers with the usage line, not with a message of its own");
        assertEquals(0, this.countOf(target, Material.STONE),
                "a refused /give put an item in the inventory anyway: the zero that was typed became a default stack");
    }

    /**
     * With {@code drop-items-if-full} off, a full inventory used to answer twice for one give: "Giving 64 of stone
     * to Steve" before the items were offered, then "Not enough space" for the very items the first line had said
     * were on their way.
     */
    @Test
    public void giveToAFullInventoryAnswersOnceAndOnlyWithTheFailure() throws Exception {
        final PlayerMock target = this.server.addPlayer("giveFullTarget");
        this.ess.getUser(target);
        // Every slot the inventory reports, offhand included: Inventories#parseInventoryData counts the offhand
        // slot as usable space, so a 36-slot fill left the sixty-four stone somewhere to go.
        final ItemStack full = new ItemStack(Material.STONE, 64);
        for (int slot = 0; slot < target.getInventory().getContents().length; slot++) {
            target.getInventory().setItem(slot, full.clone());
        }
        this.drainConsole();

        this.command("give").run(this.server, this.console(), "give",
                new String[]{"giveFullTarget", "stone", "64"});

        final String said = this.drainConsole();
        assertFalse(said.contains(this.expected("giveSpawn", 64, "stone", target.getDisplayName())),
                "/give to a full inventory still claims the items were given: " + said);
        assertTrue(said.contains(this.expected("giveSpawnFailure", 64, "stone", target.getDisplayName())),
                "/give to a full inventory did not say the items were not given: " + said);
    }

    /** The amount of one material a player holds, wherever in the inventory it sits. */
    private int countOf(final PlayerMock player, final Material material) {
        int found = 0;
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                found += item.getAmount();
            }
        }
        return found;
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, new String[0]);
    }

    private dev.essence.core.CommandSource console() {
        return new dev.essence.core.CommandSource(this.ess, this.server.getConsoleSender());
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

    /** Runs the body with {@code Essence.TESTING} off and exactly these nodes granted to the player. */
    private void asPermitted(final PlayerMock player, final PermittedRun body, final String... nodes) throws Exception {
        final PermissionAttachment[] attachments = new PermissionAttachment[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            attachments[i] = player.addAttachment(this.ess, nodes[i], true);
        }
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = testing;
            for (final PermissionAttachment attachment : attachments) {
                attachment.remove();
            }
        }
    }

    /** A command body that is allowed to throw, so a permission-gated case can be driven from a lambda. */
    private interface PermittedRun {
        void run() throws Exception;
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
