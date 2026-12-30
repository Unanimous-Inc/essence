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
package dev.essence.core.perm;

import dev.essence.core.Essence;
import dev.essence.core.User;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins the numeric permission scanner both override families share, including the grants it has to ignore.
 */
public class PermissionNumbersTest {

    private static final String LIMIT_PREFIX = "essence.homes.limit.";
    private static final String COOLDOWN_PREFIX = "essence.kits.cooldown.";

    private boolean previousTesting;

    @BeforeEach
    public void testingOff() {
        this.previousTesting = Essence.TESTING;
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = this.previousTesting;
    }

    @Test
    public void theHighestActiveNumericIntWins() {
        final List<PermissionAttachmentInfo> infos = new ArrayList<>();
        infos.add(node(LIMIT_PREFIX + "2", true));
        infos.add(node(LIMIT_PREFIX + "10", true));
        infos.add(node(LIMIT_PREFIX + "5", false));
        infos.add(node(LIMIT_PREFIX + "soon", true));
        infos.add(node(LIMIT_PREFIX + "-3", true));
        infos.add(node(LIMIT_PREFIX + "999999999999999999999", true));

        assertEquals(Integer.valueOf(10), PermissionNumbers.highestNonNegativeInt(userWith(infos), LIMIT_PREFIX),
            "the scanner did not return the highest active numeric node, or it read a denied or malformed node");
    }

    @Test
    public void theLowestActiveNumericLongWins() {
        final List<PermissionAttachmentInfo> infos = new ArrayList<>();
        infos.add(node(COOLDOWN_PREFIX + "60", true));
        infos.add(node(COOLDOWN_PREFIX + "15", true));
        infos.add(node(COOLDOWN_PREFIX + "5", false));
        infos.add(node(COOLDOWN_PREFIX + "never", true));

        assertEquals(Long.valueOf(15L), PermissionNumbers.lowestNonNegativeLong(userWith(infos), COOLDOWN_PREFIX),
            "the scanner did not return the best (smallest) active cooldown node");
    }

    @Test
    public void aZeroIsAValidOverride() {
        final List<PermissionAttachmentInfo> infos = new ArrayList<>();
        infos.add(node(COOLDOWN_PREFIX + "0", true));
        infos.add(node(COOLDOWN_PREFIX + "30", true));

        assertEquals(Long.valueOf(0L), PermissionNumbers.lowestNonNegativeLong(userWith(infos), COOLDOWN_PREFIX),
            "a zero-second cooldown node was ignored as if it were unset");
    }

    @Test
    public void noNumericNodeAnswersNull() {
        final List<PermissionAttachmentInfo> infos = new ArrayList<>();
        infos.add(node(LIMIT_PREFIX + "unlimited", true));
        infos.add(node(COOLDOWN_PREFIX + "bypass", true));

        assertNull(PermissionNumbers.highestNonNegativeInt(userWith(infos), LIMIT_PREFIX),
            "a named bypass node was read as a numeric limit");
        assertNull(PermissionNumbers.lowestNonNegativeLong(userWith(infos), COOLDOWN_PREFIX),
            "a named bypass node was read as a numeric cooldown");
    }

    @Test
    public void testingModeReadsNoOverrides() {
        final List<PermissionAttachmentInfo> infos = new ArrayList<>();
        infos.add(node(LIMIT_PREFIX + "7", true));
        infos.add(node(COOLDOWN_PREFIX + "30", true));

        Essence.TESTING = true;

        assertNull(PermissionNumbers.highestNonNegativeInt(userWith(infos), LIMIT_PREFIX),
            "the scanner read a home override while Essence.TESTING denies every permission");
        assertNull(PermissionNumbers.lowestNonNegativeLong(userWith(infos), COOLDOWN_PREFIX),
            "the scanner read a cooldown override while Essence.TESTING denies every permission");
    }

    private static PermissionAttachmentInfo node(final String permission, final boolean value) {
        final PermissionAttachmentInfo info = mock(PermissionAttachmentInfo.class);
        when(info.getPermission()).thenReturn(permission);
        when(info.getValue()).thenReturn(value);
        return info;
    }

    private static User userWith(final List<PermissionAttachmentInfo> infos) {
        final Player player = mock(Player.class);
        when(player.isOnline()).thenReturn(true);
        when(player.getEffectivePermissions()).thenReturn(new LinkedHashSet<>(infos));
        final User user = mock(User.class);
        when(user.getBase()).thenReturn(player);
        return user;
    }
}
