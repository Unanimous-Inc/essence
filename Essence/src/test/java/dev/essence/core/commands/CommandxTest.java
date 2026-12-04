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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Plain text sent to /x is chat; only a leading slash makes a part a command. */
public class CommandxTest {

    @Test
    public void plainTextIsNotACommand() {
        assertNull(Commandx.commandBody("hii"));
        assertNull(Commandx.commandBody("gamemode creative"));
        assertNull(Commandx.explicitChatMessage("hii"));
    }

    @Test
    public void leadingSlashMarksACommand() {
        assertEquals("gamemode creative", Commandx.commandBody("/gamemode creative"));
        assertEquals("gamemode creative", Commandx.commandBody("/ gamemode creative "));
        assertEquals("", Commandx.commandBody("/"));
    }

    @Test
    public void explicitChatPrefixStillForcesChat() {
        assertEquals("hello", Commandx.explicitChatMessage("c:hello"));
        assertEquals("hello", Commandx.explicitChatMessage("C: hello"));
        assertEquals("hi there", Commandx.explicitChatMessage("chat:hi there"));
        assertEquals("", Commandx.explicitChatMessage("c:"));
        assertNull(Commandx.explicitChatMessage("chat hello"));
    }
}
