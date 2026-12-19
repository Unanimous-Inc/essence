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

import dev.essence.core.Enchantments;
import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.enchantments.Enchantment;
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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the fourth ten core commands in alphabetical order: {@code depth},
 * {@code disposal}, {@code eco}, {@code editsign}, {@code enchant}, {@code enderchest}, {@code essence},
 * {@code exp}, {@code ext} and {@code feed}.
 *
 * <p>Three cases here failed before this batch:</p>
 *
 * <ul>
 *   <li>{@code /exp take 5} from the console reached {@code setExp} with a null user, so it threw a
 *       {@code NullPointerException} and the console read "an internal error occurred" instead of the
 *       usage line.</li>
 *   <li>{@code /enchant}'s tab completion offered every enchantment in the game while the run path
 *       applies only the ones the sender holds a node for.</li>
 *   <li>{@code /eco give bob} reached the usage line through an {@code IndexOutOfBoundsException} rather
 *       than through the argument check the other sub-commands use.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch04Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "depth", "disposal", "eco", "editsign", "enchant", "enderchest", "essence", "exp", "ext", "feed");

    /** The five of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList(
            "depth", "disposal", "editsign", "enchant", "enderchest");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch04World");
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
        for (final String name : Arrays.asList("eco", "exp", "ext")) {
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
    public void expTakeFromTheConsoleAnswersWithTheUsageLine() throws Exception {
        this.drainConsole();

        final PluginCommand command = this.server.getPluginCommand("exp");
        assertNotNull(command, "plugin.yml no longer declares /exp");
        this.ess.onCommand(this.server.getConsoleSender(), command, "exp", new String[]{"take", "5"});

        final String said = this.drainConsole();
        assertFalse(said.contains(this.expected("internalError")),
                "/exp take 5 from the console threw its way to the internal error message: the take branch "
                        + "reached setExp with the console's null user, which is the one branch that does not "
                        + "guard it. It read: " + said);
        assertTrue(said.contains(this.expected("commandHelpLine1", "exp")),
                "/exp take 5 from the console did not answer with the usage line: " + said);
    }

    @Test
    public void ecoGiveWithoutAnAmountAnswersWithTheUsageLine() throws Exception {
        final PlayerMock staff = this.server.addPlayer("ecoNoAmount");
        this.ess.getUser(staff);
        final PlayerMock target = this.server.addPlayer("ecoNoAmountTarget");
        this.ess.getUser(target);
        final PluginCommand command = this.server.getPluginCommand("eco");
        assertNotNull(command, "plugin.yml no longer declares /eco");

        this.drain(staff);
        this.asPermitted(staff, () -> this.ess.onCommand(staff, command, "eco",
                new String[]{"give", "ecoNoAmountTarget"}), "essence.eco");

        final String said = this.drain(staff);
        assertTrue(said.contains(this.expected("commandHelpLine1", "eco")),
                "/eco give <player> with no amount did not answer with the usage line: " + said);
        assertFalse(said.contains(this.expected("internalError")), said);
        assertEquals(0, java.math.BigDecimal.ZERO.compareTo(this.ess.getUser(target).getMoney()),
                "a refusal must not have moved any money");
    }

    @Test
    public void enchantOffersOnlyTheEnchantmentsTheSenderHoldsANodeFor() throws Exception {
        final PlayerMock player = this.server.addPlayer("enchantCompletions");
        final User user = this.ess.getUser(player);
        player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));

        assertEquals(0, this.completions(player, user).size(),
                "/enchant completed every enchantment in the game for a sender holding no "
                        + "essence.enchantments.<name> node, while the run path applies only the nodes it holds");

        final Enchantment one = Enchantments.entrySet().iterator().next().getValue();
        final String realName = Enchantments.getRealName(one);
        final List<String> expectedKeys = new java.util.ArrayList<>();
        for (final Map.Entry<String, Enchantment> entry : Enchantments.entrySet()) {
            if (realName.equals(Enchantments.getRealName(entry.getValue()))) {
                expectedKeys.add(entry.getKey());
            }
        }
        this.asPermitted(player, () -> assertEquals(expectedKeys, this.completions(player, user),
                "/enchant did not complete exactly the enchantment the sender holds a node for"),
                "essence.enchantments." + realName);
    }

    private List<String> completions(final PlayerMock player, final User user) {
        final PluginCommand command = this.server.getPluginCommand("enchant");
        assertNotNull(command, "plugin.yml no longer declares /enchant");
        final List<String> completions = this.command("enchant").tabComplete(this.server, user, "enchant", command,
                new String[]{""});
        assertNotNull(completions, "/enchant returned null completions instead of a list");
        return completions;
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, new String[0]);
    }

    /** A command instance wired to the loaded plugin, without going through the dispatcher. */
    /**
     * `/feed Somebody` without `essence.feed.others` fed the sender: the loop was gated on the node and the fall-through
     * fed whoever ran the command, so a player who named someone else was fed themselves and told nothing about it.
     */
    @Test
    public void feedRefusesATargetTheSenderCannotReach() {
        final PlayerMock sender = this.server.addPlayer("feedSender");
        final PlayerMock target = this.server.addPlayer("feedTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);
        sender.setFoodLevel(6);
        target.setFoodLevel(4);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("feed").run(this.server, user, "feed", new String[]{"feedTarget"}),
                "/feed with a named target and no essence.feed.others fed the sender instead of saying the target is "
                        + "not theirs to feed");

        assertEquals(this.expected("noPerm", "essence.feed.others"), plain(thrown.getMessage()));
        assertEquals(6, sender.getFoodLevel(),
                "a refused /feed fed the sender, which is the player the command was not about");
        assertEquals(4, target.getFoodLevel(), "a refused /feed must not have fed the target either");
    }

    /**
     * `/ext Somebody` without `essence.ext.others` put out the sender's own fire: the named target was ignored and the
     * player who asked was extinguished themselves, with `extinguish` for a command they did not run on themselves.
     */
    @Test
    public void extRefusesATargetTheSenderCannotReach() {
        final PlayerMock sender = this.server.addPlayer("extSender");
        final PlayerMock target = this.server.addPlayer("extTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);
        sender.setFireTicks(60);
        target.setFireTicks(40);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("ext").run(this.server, user, "ext", new String[]{"extTarget"}),
                "/ext with a named target and no essence.ext.others extinguished the sender instead of saying the "
                        + "target is not theirs to extinguish");

        assertEquals(this.expected("noPerm", "essence.ext.others"), plain(thrown.getMessage()));
        assertEquals(60, sender.getFireTicks(),
                "a refused /ext put out the sender, which is the player the command was not about");
        assertEquals(40, target.getFireTicks(), "a refused /ext must not have extinguished the target either");
    }

    /**
     * `/back Somebody` without `essence.back.others` answered as if the sender had asked to go back themselves: the
     * name was discarded and the sender's own last location, or its absence, decided the outcome.
     */
    @Test
    public void backRefusesATargetTheSenderCannotReach() {
        final PlayerMock sender = this.server.addPlayer("backSender");
        final PlayerMock target = this.server.addPlayer("backTarget");
        final User user = this.ess.getUser(sender);
        final User targetUser = this.ess.getUser(target);
        targetUser.setLastLocation();

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("back").run(this.server, user, "back", new String[]{"backTarget"}),
                "/back with a named player and no essence.back.others answered about the sender's own last location "
                        + "instead of refusing the name the sender typed");

        assertEquals(this.expected("noPerm", "essence.back.others"), plain(thrown.getMessage()));
    }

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
