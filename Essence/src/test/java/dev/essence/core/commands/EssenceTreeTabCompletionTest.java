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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence <TAB>} offers only the nodes its sender holds a permission for.
 *
 * <p>Before this, the tree listed every node name to every sender while each node's own {@code run} answered
 * {@code noPerm} - a sender holding only {@code essence.essence} was taught {@code /essence dump}, {@code /essence
 * cleanup} and the rest, and every one of them refused. A node now states its permission with the code that checks it
 * ({@link EssenceTreeNode#permissions()}), and this case is what keeps the listing honest.</p>
 */
public class EssenceTreeTabCompletionTest {

    private ServerMock server;
    private Essence ess;
    private Commandessence tree;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.tree = new Commandessence();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aSenderHoldingNoNodeIsOfferedNoneOfThem() {
        final PlayerMock player = this.server.addPlayer("plain");
        final List<String> offered = complete(player);

        assertFalse(offered.contains("dump"),
                "a sender holding nothing is offered 'dump', and /essence dump answers noPerm for that sender: the "
                        + "completion taught a sub-command the run refuses. Offered: " + offered);
        assertFalse(offered.contains("cleanup"),
                "a sender holding nothing is offered 'cleanup', and /essence cleanup answers noPerm for that sender. "
                        + "Offered: " + offered);
        assertTrue(offered.isEmpty(),
                "a sender holding none of the nodes their sub-commands require is still offered " + offered
                        + ", so the tree lists words nobody can run");
    }

    @Test
    public void aSenderHoldingOneNodeIsOfferedThatNodeAndNoOther() {
        final PlayerMock player = this.server.addPlayer("dumper");
        player.addAttachment(this.ess, "essence.essence.dump", true);
        // User.isAuthorized answers false for every node while Essence.TESTING is set, so the allowed direction can
        // only be shown with it cleared.
        Essence.TESTING = false;
        try {
            final List<String> offered = complete(player);

            assertTrue(offered.contains("dump"),
                    "a sender holding essence.essence.dump is not offered 'dump', so the completion hides a node the "
                            + "run would accept. Offered: " + offered);
            assertFalse(offered.contains("reload"),
                    "a sender holding only essence.essence.dump is offered 'reload', whose run answers noPerm for that "
                            + "sender. Offered: " + offered);
            assertFalse(offered.contains("homes"),
                    "a sender holding only essence.essence.dump is offered 'homes', whose run answers noPerm for that "
                            + "sender. Offered: " + offered);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSenderHoldingOneHalfOfHomesIsOfferedHomes() {
        final PlayerMock player = this.server.addPlayer("homeDeleter");
        player.addAttachment(this.ess, "essence.essence.homes.delete", true);
        Essence.TESTING = false;
        try {
            final List<String> offered = complete(player);

            assertTrue(offered.contains("homes"),
                    "'homes' states both of its halves (essence.essence.homes.fix and essence.essence.homes.delete) "
                            + "and is visible to a sender holding either, so a sender holding one half must be offered "
                            + "it. Offered: " + offered);
            assertFalse(offered.contains("reload"),
                    "a sender holding only one half of homes is offered 'reload', whose run answers noPerm for that "
                            + "sender. Offered: " + offered);
        } finally {
            Essence.TESTING = true;
        }
    }

    /** The tree's completion for the node word, driven the way {@code EssenceCommand} drives it. */
    private List<String> complete(final PlayerMock player) {
        return this.tree.getTabCompleteOptions(this.server, new CommandSource(this.ess, player), "essence",
                new String[]{""});
    }
}
