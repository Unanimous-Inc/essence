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
package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.userstorage.ModernUserMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what {@code /essence homes fix} tells the sender when removing an invalid home fails for a reason other than
 * the store's own write refusal.
 *
 * <p>{@code HomesCommand#removeHome} answers an {@code IllegalStateException} with {@code errorWithMessage}, but any
 * other exception only reaches the log: the caller then counts the home as refused and suppresses the
 * {@code fixedHomes} line, so the operator is left with "Deleting invalid homes..." and no result at all.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HomesFixRefusalTellsTheSenderTest {

    private static final long WAIT_MILLIS = 5000L;

    private ServerMock server;
    private Essence ess;
    private HomesCommand command;
    private Field userMapField;
    private ModernUserMap originalUsers;

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.command = new HomesCommand();
        final Field essence = EssenceTreeNode.class.getDeclaredField("ess");
        essence.setAccessible(true);
        essence.set(this.command, this.ess);
        this.userMapField = Essence.class.getDeclaredField("userMap");
        this.userMapField.setAccessible(true);
        this.originalUsers = this.ess.getUsers();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.drainConsole();
    }

    @Test
    public void aHomeThatFailsToDeleteIsNamedToTheSender() throws Exception {
        final UUID ghostId = UUID.randomUUID();
        final User ghost = mock(User.class);
        when(ghost.getName()).thenReturn("homesGhost");
        when(ghost.getHomes()).thenReturn(Collections.singletonList("ghost"));
        when(ghost.getHome("ghost")).thenReturn(null);
        doThrow(new RuntimeException("disk is on fire")).when(ghost).delHome("ghost");

        final ModernUserMap users = mock(ModernUserMap.class);
        when(users.getAllUserUUIDs()).thenReturn(Collections.singleton(ghostId));
        when(users.loadUncachedUser(ghostId)).thenReturn(ghost);

        this.userMapField.set(this.ess, users);
        try {
            this.command.run(new CommandSource(this.ess, this.server.getConsoleSender()), "essence",
                    new String[] {"fix"});
            final String said = this.drainConsoleUntil("homesGhost", WAIT_MILLIS);

            assertTrue(said.contains("Deleting invalid homes"),
                    "the fixture never reached the fix sweep, so this case cannot show what a failed deletion"
                            + " says: [" + said + "]");
            assertTrue(said.contains("homesGhost") && said.contains("ghost"),
                    "/essence homes fix could not delete the home 'ghost' of homesGhost and the sender read nothing"
                            + " naming either of them, so the home that is still there is invisible: [" + said + "]");
            assertTrue(said.contains("disk is on fire"),
                    "/essence homes fix did not tell the sender why the home could not be deleted: [" + said + "]");
        } finally {
            this.userMapField.set(this.ess, this.originalUsers);
            Essence.TESTING = true;
        }
    }

    private String drainConsoleUntil(final String expected, final long waitMillis) throws InterruptedException {
        final StringBuilder said = new StringBuilder();
        final long deadline = System.currentTimeMillis() + waitMillis;
        while (System.currentTimeMillis() < deadline) {
            this.server.getScheduler().performTicks(1L);
            this.appendConsoleMessages(said);
            if (said.indexOf(expected) >= 0 && said.indexOf("disk is on fire") >= 0) {
                break;
            }
            Thread.sleep(20L);
        }
        return said.toString();
    }

    private void drainConsole() {
        this.appendConsoleMessages(new StringBuilder());
    }

    private void appendConsoleMessages(final StringBuilder said) {
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) this.server.getConsoleSender();
        String next = console.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = console.nextMessage();
        }
    }
}
