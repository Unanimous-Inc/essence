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
package dev.essence.core.punishments;

import dev.essence.core.CommandSource;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the punishment-history family decision the command and the menu row share: the base view node covers every
 * status, each per-status node covers its own status, and neither the others nor the all-history node opens the
 * history on its own.
 */
public class PunishmentVisibilityTest {

    @Test
    public void theBaseViewNodeCoversEveryStatus() {
        final Set<String> held = Collections.singleton(PunishmentVisibility.VIEW_NODE);
        assertEquals(Arrays.asList(PunishmentStatus.values()), PunishmentVisibility.statuses(source(held)));
        assertTrue(PunishmentVisibility.mayView(source(held)),
                "a holder of essence.punishments.view could not open punishment history");
    }

    @Test
    public void eachPerStatusNodeCoversOnlyItsOwnStatus() {
        for (final PunishmentStatus status : PunishmentStatus.values()) {
            final String node = PunishmentVisibility.STATUS_PREFIX + status.id();
            final Set<String> held = Collections.singleton(node);
            final List<PunishmentStatus> allowed = PunishmentVisibility.statuses(source(held));
            assertEquals(Collections.singletonList(status), allowed,
                    "a holder of " + node + " was allowed a status other than their own");
            assertTrue(PunishmentVisibility.mayView(source(held)),
                    "a holder of " + node + " could not open punishment history");
        }
    }

    @Test
    public void aNodeBesideTheStatusFamilyDoesNotOpenTheHistory() {
        for (final String node : Arrays.asList(PunishmentVisibility.OTHERS_NODE, PunishmentVisibility.ALL_NODE)) {
            final Set<String> held = Collections.singleton(node);
            assertTrue(PunishmentVisibility.statuses(source(held)).isEmpty(),
                    node + " named a readable status");
            assertFalse(PunishmentVisibility.mayView(source(held)),
                    node + " alone opened punishment history");
        }
    }

    @Test
    public void noViewNodeOpensNoHistory() {
        final Set<String> held = Collections.singleton("essence.punishments");
        assertTrue(PunishmentVisibility.statuses(source(held)).isEmpty(),
                "the dispatch node alone named a readable status");
        assertFalse(PunishmentVisibility.mayView(source(held)),
                "the dispatch node alone opened punishment history");
    }

    /** A viewer answered by the held node set, without loading the plugin in this unit. */
    private static CommandSource source(final Set<String> held) {
        return new CommandSource(null, null) {
            @Override
            public boolean isAuthorized(final String permission) {
                return held.contains(permission);
            }
        };
    }
}
