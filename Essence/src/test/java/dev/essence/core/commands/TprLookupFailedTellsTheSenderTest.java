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
import dev.essence.core.RandomTeleport;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * Pins what {@code /tpr} tells the sender when the random location lookup itself fails.
 *
 * <p>{@code Commandtpr} sends {@code tprSuccess} before the lookup resolves and attaches only a {@code thenAccept} to
 * the lookup future, so a lookup that fails exceptionally leaves the sender on the success line with no result. The
 * lookup is stubbed to fail so this is the exceptional path rather than the chunk-load hang, which no handler here
 * covers.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TprLookupFailedTellsTheSenderTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtpr command;
    private RandomTeleport realRandomTeleport;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tprLookupWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.ess.getRandomTeleport().setCenter("wild", new Location(this.world, 0.5, 64.0, 0.5));
        this.command = new Commandtpr();
        this.command.setEssence(this.ess);
        this.realRandomTeleport = this.ess.getRandomTeleport();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        this.putRandomTeleport(this.realRandomTeleport);
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        this.putRandomTeleport(this.realRandomTeleport);
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void aFailedLookupIsAnnouncedToThePlayerWhoAsked() throws Exception {
        final PlayerMock owner = this.server.addPlayer("tprLookupOwner");
        owner.teleport(new Location(this.world, 20.5, 64.0, 20.5));
        this.attachments.add(owner.addAttachment(this.ess, "essence.tpr", true));
        final User user = this.ess.getUser(owner);
        this.failLookups();
        this.drain(owner);

        try {
            this.command.run(this.server, user, "tpr", new String[] {"wild"});
        } catch (final NoChargeException endsTheCommand) {
            // /tpr always ends by throwing this; the dispatcher swallows it, and a test that calls run directly has
            // to do the same or it reports the command's normal exit as a failure.
        }

        final String said = this.drain(owner);
        assertTrue(said.contains("did not happen"),
                "/tpr read the player 'Teleporting to a random location...' and then the location lookup failed, yet "
                        + "nothing told them the teleport did not happen: [" + said + "]");
    }

    @Test
    public void aFailedLookupIsAnnouncedToTheOperatorAndThePlayerTheyNamed() throws Exception {
        final PlayerMock target = this.server.addPlayer("tprLookupTarget");
        target.teleport(new Location(this.world, 30.5, 64.0, 30.5));
        this.ess.getUser(target);
        final PlayerMock operator = this.server.addPlayer("tprLookupOperator");
        this.attachments.add(operator.addAttachment(this.ess, "essence.tpr", true));
        this.attachments.add(operator.addAttachment(this.ess, "essence.tpr.others", true));
        final User operatorUser = this.ess.getUser(operator);
        this.failLookups();
        this.drain(target);
        this.drain(operator);

        try {
            this.command.run(this.server, operatorUser, "tpr", new String[] {"wild", target.getName()});
        } catch (final NoChargeException endsTheCommand) {
            // See the note in the case above: the dispatcher swallows this, so a direct run has to as well.
        }

        final String operatorHeard = this.drain(operator);
        assertTrue(operatorHeard.contains("did not happen"),
                "the operator typed /tpr <location> <player> and the location lookup failed, yet the operator was told "
                        + "nothing, so they believe somebody was moved who never was: [" + operatorHeard + "]");
        final String targetHeard = this.drain(target);
        assertTrue(targetHeard.contains("did not happen"),
                "the player named in /tpr <location> <player> read 'Teleporting to a random location...' and the "
                        + "location lookup failed, yet nothing told them the teleport did not happen: ["
                        + targetHeard + "]");
    }

    private void failLookups() throws Exception {
        final CompletableFuture<Location> failed = new CompletableFuture<>();
        failed.completeExceptionally(new TranslatableException("tprWorldNotLoaded", "wild"));
        final RandomTeleport stub = mock(RandomTeleport.class);
        doReturn(this.realRandomTeleport.hasLocation("wild")).when(stub).hasLocation("wild");
        doReturn(this.realRandomTeleport.getCenter("wild")).when(stub).getCenter("wild");
        doReturn(this.realRandomTeleport.getMinRange("wild")).when(stub).getMinRange("wild");
        doReturn(this.realRandomTeleport.getMaxRange("wild")).when(stub).getMaxRange("wild");
        doReturn(failed).when(stub).getRandomLocation("wild");
        this.putRandomTeleport(stub);
    }

    private void putRandomTeleport(final RandomTeleport randomTeleport) {
        try {
            final Field field = Essence.class.getDeclaredField("randomTeleport");
            field.setAccessible(true);
            field.set(this.ess, randomTeleport);
        } catch (final ReflectiveOperationException e) {
            throw new IllegalStateException("the Essence.randomTeleport field could not be replaced for this case", e);
        }
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
