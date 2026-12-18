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
import dev.essence.core.ProviderFactory;
import dev.essence.core.Settings;
import dev.essence.core.SpawnMob;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.provider.Provider;
import dev.essence.legacy.provider.WorldInfoProvider;
import dev.essence.legacy.provider.providers.FixedHeightWorldInfoProvider;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the twelfth ten core commands in alphabetical order: {@code showkit},
 * {@code skull}, {@code smithingtable}, {@code socialspy}, {@code spawn}, {@code spawner},
 * {@code spawnmob}, {@code speed}, {@code stonecutter} and {@code sudo}.
 *
 * <p>One case fails before this batch:</p>
 *
 * <ul>
 *   <li>{@code /speed <type> <value> <player>} without {@code essence.speed.others} set the sender's own
 *       speed and said nothing about the named player.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch12Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "showkit", "skull", "smithingtable", "socialspy", "spawn", "spawner", "spawnmob", "speed",
            "stonecutter", "sudo");

    /** The four of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList(
            "showkit", "skull", "smithingtable", "stonecutter");

    /** The mob the spawn cases ask for, spelled the way {@code /spawnmob} takes it. */
    private static final String CREEPER = "creeper";

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch12World");
        this.installWorldInfoProvider();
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
    public void speedRefusesATargetTheSenderCannotSet() {
        final PlayerMock sender = this.server.addPlayer("speedSender");
        final PlayerMock target = this.server.addPlayer("speedTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("speed").run(this.server, user, "speed",
                        new String[]{"walk", "2", "speedTarget"}),
                "/speed <type> <value> <player> from a sender without essence.speed.others set the sender's "
                        + "own speed and said nothing about the named player");

        assertEquals(this.expected("noPerm", "essence.speed.others"), plain(thrown.getMessage()));
        assertEquals(0.2F, sender.getWalkSpeed(), 0.001F,
                "a refused /speed changed the sender's own speed anyway");
    }

    /**
     * A {@code spawnmob-limit} below one switches the command off, so {@code /spawnmob creeper} has to say
     * so and leave the world alone. Before the fix, a limit of zero shrank the mob list to nothing and the
     * command died with an internal error instead of answering.
     */
    @Test
    public void spawnMobLimitOfZeroRefusesAndSpawnsNothing() throws Exception {
        final PlayerMock player = this.server.addPlayer("zeroLimit");
        final User user = this.ess.getUser(player);
        final int entities = this.world.getEntities().size();
        final int creepers = this.creepers();

        this.spawnMobLimit(0);
        try {
            final TranslatableException thrown = assertThrows(TranslatableException.class,
                    () -> this.spawnCreeper(player, user, this.spawnPocket(), 1),
                    "spawnmob-limit: 0 has to refuse the command, not fail inside it");

            assertEquals(this.expected("spawnMobLimitDisabled"), plain(thrown.getMessage()));
        } finally {
            this.spawnMobLimit(10);
        }

        assertEquals(entities, this.world.getEntities().size(),
                "a refused /spawnmob with spawnmob-limit: 0 spawned an entity anyway");
        assertEquals(creepers, this.creepers(),
                "a refused /spawnmob with spawnmob-limit: 0 spawned a creeper anyway");
    }

    /**
     * The refusal is about the zero rather than the command: the same spawn under a normal limit puts the
     * creeper in the world, so the case above cannot pass on a fixture that refuses everything.
     */
    @Test
    public void spawnMobLimitOfTenStillSpawnsTheCreeper() throws Exception {
        final PlayerMock player = this.server.addPlayer("tenLimit");
        final User user = this.ess.getUser(player);
        final int entities = this.world.getEntities().size();
        final int creepers = this.creepers();

        this.spawnMobLimit(10);
        this.spawnCreeper(player, user, this.spawnPocket(), 1);

        assertEquals(entities + 1, this.world.getEntities().size(),
                "a /spawnmob creeper within spawnmob-limit: 10 did not add an entity to the world");
        assertEquals(creepers + 1, this.creepers(),
                "a /spawnmob creeper within spawnmob-limit: 10 spawned no creeper");
    }

    /**
     * Runs the spawn {@code /spawnmob creeper} performs, at a destination instead of a ray trace: MockBukkit
     * 4.76.1 leaves {@code LivingEntity#getTargetBlock} unimplemented, so the player-facing overload aborts
     * the case before it reaches the limit. {@link Essence#TESTING} makes every authorisation answer false,
     * so the creeper node is granted with the flag cleared for the call and the fixture holds no other node.
     */
    private void spawnCreeper(final PlayerMock player, final User user, final Location at, final int count) throws Exception {
        player.addAttachment(this.ess, "essence.spawnmob." + CREEPER, true);
        Essence.TESTING = false;
        try {
            SpawnMob.spawnmob(this.ess, this.server, user.getSource(), user, at,
                    SpawnMob.mobParts(CREEPER), SpawnMob.mobData(CREEPER), count);
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * Gives the plugin a {@link WorldInfoProvider}. {@link Essence#TESTING} makes the plugin skip provider
     * selection while it enables, so the safe-destination lookup a spawn performs would dereference null on
     * every location the fixture can offer.
     */
    private void installWorldInfoProvider() {
        try {
            final Field selected = ProviderFactory.class.getDeclaredField("providers");
            selected.setAccessible(true);
            @SuppressWarnings("unchecked")
            final Map<Class<? extends Provider>, Provider> providers =
                    (Map<Class<? extends Provider>, Provider>) selected.get(this.ess.getProviders());
            providers.put(WorldInfoProvider.class, new FixedHeightWorldInfoProvider());
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("ProviderFactory no longer keeps its selected providers in a providers map, "
                    + "so the spawn fixture cannot supply the world info provider it needs", ex);
        }
    }

    /**
     * A spot the safe-destination lookup accepts: light blocks to stand in and stone to stand on, because
     * every position over air reads as unsafe and the lookup then walks off to a hole in the floor.
     */
    private Location spawnPocket() {
        this.world.getBlockAt(0, 99, 0).setType(Material.STONE);
        this.world.getBlockAt(0, 100, 0).setType(Material.LIGHT);
        this.world.getBlockAt(0, 101, 0).setType(Material.LIGHT);
        return new Location(this.world, 0.5, 100, 0.5);
    }

    /** How many creepers the fixture world holds, counted without relying on a class lookup. */
    private int creepers() {
        int found = 0;
        for (final Entity entity : this.world.getEntities()) {
            if (entity.getType() == EntityType.CREEPER) {
                found++;
            }
        }
        return found;
    }

    /**
     * Writes {@code spawnmob-limit} into the live configuration {@link Settings} reads, so a case does not
     * depend on what the shipped {@code config.yml} carries.
     */
    private void spawnMobLimit(final int limit) {
        ((Settings) this.ess.getSettings()).getConfig().setProperty("spawnmob-limit", limit);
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
