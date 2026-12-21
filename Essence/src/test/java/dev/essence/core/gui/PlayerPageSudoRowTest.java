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
package dev.essence.core.gui;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a player page offers the {@code sudo} rows only for a player {@code /sudo} would act on.
 *
 * <p>{@code Commandsudo#updatePlayer} answers {@code sudoExempt} and does nothing when the target holds
 * {@code essence.sudo.exempt} and the sender does not hold {@code essence.sudo.bypass}. The player page checks only
 * the viewer's {@code essence.sudo}, so a staffer who cannot bypass the exemption is offered three rows — sudo, sudo
 * chat, sudo silent — that click into a target the command refuses. A row that cannot work is worse than a missing
 * row, and this is the page where it is clicked.
 *
 * <p>The case asserts both halves on one page type: the rows are offered for a target the command would act on, and
 * they are not offered for an exempt one. {@code Essence.TESTING} is cleared after the plugin load, because the menu
 * gates every row through the real permission handler and the TESTING override makes every check fail.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PlayerPageSudoRowTest {

    private static final String SUDO_NODE = "essence.sudo";
    private static final String EXEMPT_NODE = "essence.sudo.exempt";
    private static final String BYPASS_NODE = "essence.sudo.bypass";

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("sudoRowWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        // onDisable asks a provider whether the server is stopping unless TESTING short-circuits it.
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void thePlayerPageOffersSudoOnlyWhereTheCommandWouldAct() {
        final PlayerMock staffer = this.player("sudoStaffer");
        this.grant(staffer, SUDO_NODE);
        final PlayerMock ordinary = this.player("sudoOrdinary");
        final PlayerMock exempt = this.player("sudoExempt");
        this.grant(exempt, EXEMPT_NODE);

        final List<String> forOrdinary = this.pageFor(staffer, ordinary);
        assertTrue(forOrdinary.contains("sudo"), "a staffer holding essence.sudo is not offered the sudo row for a"
                + " player /sudo would act on, so this case cannot show which targets the row is withheld for: "
                + forOrdinary);

        final List<String> forExempt = this.pageFor(staffer, exempt);
        assertFalse(forExempt.contains("sudo"), "a row that cannot work: the player page offers the sudo"
                + " rows for a target holding essence.sudo.exempt while the staffer holds only essence.sudo and not"
                + " essence.sudo.bypass. Commandsudo#updatePlayer answers sudoExempt and touches nobody, so the rows"
                + " lead into a refusal the page already knew about. Page for the exempt target: " + forExempt);
    }

    /** The row ids the player page offers for {@code target}, opened the way a click opens it. */
    private List<String> pageFor(final PlayerMock viewer, final PlayerMock target) {
        this.menus.openPlayerDetail(viewer, target.getName(), MenuHolder.Type.PLAYERS);
        final MenuHolder holder = (MenuHolder) viewer.getOpenInventory().getTopInventory().getHolder();
        return holder.getEntries();
    }

    private PlayerMock player(final String name) {
        return this.server.addPlayer(name);
    }

    private void grant(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, true));
    }

    /**
     * A TESTING load skips the metrics wrapper, and opening a menu writes the GUI-open counter through it.
     *
     * <p>The stub keeps a real registry: {@code MetricsAccess.add} writes through {@code getRegistry()} before it
     * null-checks anything, and the wrapper holds that registry in a final field.</p>
     */
    private void stubMetrics() {
        final MetricsWrapper metrics = Mockito.mock(MetricsWrapper.class);
        Mockito.when(metrics.getRegistry()).thenReturn(new MetricsRegistry());
        try {
            final Field field = Essence.class.getDeclaredField("metrics");
            field.setAccessible(true);
            field.set(this.ess, metrics);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer holds its metrics wrapper in a metrics field", ex);
        }
    }
}
