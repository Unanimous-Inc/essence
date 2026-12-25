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
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins that {@code /jump} reads its argument as one of the two lock words, not as any word containing "lock".
 *
 * <p>{@code Commandjump} tested {@code args[0].contains("lock")}, so {@code /jump block} flipped the player's
 * right-click-jump setting, and a player without {@code essence.jump.lock} who typed {@code /jump lock} fell through
 * to a teleport instead of being told which node they lacked.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class JumpLockWordTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.server.addSimpleWorld("jumpWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @AfterEach
    public void resetPlayers() {
        Essence.TESTING = true;
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aWordThatOnlyContainsLockDoesNotFlipTheSetting() throws Exception {
        final User user = this.player("jumpBlockTyper", true);

        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> this.jump(user, "block"),
                    "/jump block was accepted as a lock word and changed the player's right-click jump setting");
        } finally {
            Essence.TESTING = true;
        }

        assertFalse(user.isFlyClickJump(),
                "a word that merely contains 'lock' flipped the right-click jump setting");
    }

    @Test
    public void aLockWordWithoutTheNodeIsRefusedRatherThanJumping() {
        final User user = this.player("jumpLockless", false);

        Essence.TESTING = false;
        final TranslatableException refused;
        try {
            refused = assertThrows(TranslatableException.class,
                    () -> this.jump(user, "lock"),
                    "a player without essence.jump.lock typed /jump lock and was teleported instead of refused");
        } finally {
            Essence.TESTING = true;
        }

        assertEquals("noPerm", refused.getTlKey(),
                "the refusal for a lock word without the node came back as " + refused.getTlKey());
        assertEquals(1, refused.getArgs().length,
                "the refusal names no node for the player to ask for");
        assertEquals("essence.jump.lock", refused.getArgs()[0],
                "the refusal names a node other than essence.jump.lock: " + refused.getArgs()[0]);
        assertFalse(user.isFlyClickJump(),
                "the refused /jump lock still changed the right-click jump setting");
    }

    private void jump(final User user, final String argument) throws Exception {
        final Commandjump command = new Commandjump();
        command.setEssence(this.ess);
        command.run(this.server, user, "jump", new String[] {argument});
    }

    private User player(final String name, final boolean lockNode) {
        final PlayerMock player = this.server.addPlayer(name);
        player.addAttachment(this.ess, "essence.jump", true);
        if (lockNode) {
            player.addAttachment(this.ess, "essence.jump.lock", true);
        }
        this.created.add(player);
        return this.ess.getUser(player);
    }
}
