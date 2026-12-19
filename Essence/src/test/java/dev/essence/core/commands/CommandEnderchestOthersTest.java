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
import org.bukkit.event.inventory.InventoryType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /enderchest <player>} without {@code essence.enderchest.others}: the target stays the sender, so the
 * caller's own ender chest opens and looks like the one they named — the next item a viewer moves lands in the wrong
 * inventory.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandEnderchestOthersTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("enderchestOthersWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aNamedPlayerIsRefusedWithoutTheOthersNode() throws Exception {
        final PlayerMock sender = this.server.addPlayer("ecSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("ecTarget");
        this.ess.getUser(target);

        final Commandenderchest command = new Commandenderchest();
        command.setEssence(this.ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, user, "enderchest", new String[]{"ecTarget"}),
                "/enderchest Somebody without essence.enderchest.others opened the sender's own ender chest, which "
                        + "looks like the container the sender named");

        assertEquals(this.expected("noPerm", "essence.enderchest.others"), plain(thrown.getMessage()));
        assertEquals(InventoryType.CRAFTING, sender.getOpenInventory().getType(),
                "a refused /enderchest still opened a container, so the sender was looking at the wrong inventory and "
                        + "could not tell");
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }
}
