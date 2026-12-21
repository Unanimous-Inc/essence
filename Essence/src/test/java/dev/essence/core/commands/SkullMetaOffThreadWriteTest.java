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
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockito.stubbing.Answer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that {@code /skull} writes the head's item meta on the server thread.
 *
 * <p>The command resolves the owner's profile on a worker thread because the lookup is an HTTP request, and item meta
 * is main-thread state: {@code setOwnerProfile}, {@code setOwner}, {@code setOwningPlayer} and {@code setDisplayName}
 * belong to the thread that owns the item, not to the thread that fetched the profile. Writing them from the worker is
 * what threw {@code AsyncTaskException: ConcurrentModificationException} out of this command's own test in the suite,
 * and on a live server it is the same fault without a convenient stack.</p>
 *
 * <p>The observation is the thread, not a crash: every meta write is recorded with the thread that performed it, so the
 * case is deterministic where the race is not. The recipe for the case is a mocked {@link User} holding a mocked head,
 * which is also what keeps it out of any inventory the scheduler touches.</p>
 */
public class SkullMetaOffThreadWriteTest {

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** Every write to the head's meta happens on the calling thread, and the head still carries the owner it named. */
    @Test
    public void everyMetaWriteHappensOnTheServerThread() throws Throwable {
        final List<String> offThread = Collections.synchronizedList(new ArrayList<>());
        final List<String> writes = Collections.synchronizedList(new ArrayList<>());
        final AtomicReference<String> displayName = new AtomicReference<>();
        final String serverThread = Thread.currentThread().getName();

        final SkullMeta meta = mock(SkullMeta.class);
        doAnswer(writtenOn(writes, offThread, serverThread)).when(meta).setOwnerProfile(any(PlayerProfile.class));
        doAnswer(writtenOn(writes, offThread, serverThread)).when(meta).setOwningPlayer(any(OfflinePlayer.class));
        doAnswer(writtenOn(writes, offThread, serverThread)).when(meta).setOwner(anyString());
        doAnswer(invocation -> {
            displayName.set(invocation.getArgument(0));
            writes.add("setDisplayName");
            if (!serverThread.equals(Thread.currentThread().getName())) {
                offThread.add("setDisplayName on " + Thread.currentThread().getName());
            }
            return null;
        }).when(meta).setDisplayName(anyString());

        final ItemStack stack = mock(ItemStack.class);
        when(stack.getType()).thenReturn(Material.PLAYER_HEAD);
        when(stack.getItemMeta()).thenReturn(meta);

        final User user = mock(User.class);
        when(user.getName()).thenReturn("skullMetaThreadSender");
        when(user.isAuthorized("essence.skull.others")).thenReturn(true);
        when(user.getItemInHand()).thenReturn(stack);

        final Commandskull command = new Commandskull();
        command.setEssence(this.ess);
        command.run(this.server, user, "skull", new String[]{"ZombieLord"});

        TestTeardown.awaitState(this.server, "the skull command to write the head",
                () -> writes.contains("setDisplayName"));

        assertFalse(writes.isEmpty(),
                "the skull command wrote no meta at all, so this case has nothing to observe: every write it made was "
                        + writes);
        assertTrue(offThread.isEmpty(),
                "the skull command wrote the head's item meta on " + offThread + " rather than on the server thread '"
                        + serverThread + "': item meta is main-thread state, and the profile lookup is the only thing "
                        + "that needs the worker, so the writes have to come back to the thread that owns the item. "
                        + "Every write it made was " + writes);
        assertEquals("§fSkull of ZombieLord", displayName.get(),
                "the head no longer carries the owner it named, so this case is not watching the command that ships");
    }

    private static Answer<Object> writtenOn(final List<String> writes, final List<String> offThread,
                                            final String serverThread) {
        return invocation -> {
            final String method = invocation.getMethod().getName();
            writes.add(method);
            if (!serverThread.equals(Thread.currentThread().getName())) {
                offThread.add(method + " on " + Thread.currentThread().getName());
            }
            return null;
        };
    }
}
