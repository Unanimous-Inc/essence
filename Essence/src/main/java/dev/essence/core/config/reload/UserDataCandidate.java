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
package dev.essence.core.config.reload;

import dev.essence.core.UserData;
import dev.essence.core.config.holders.UserConfigHolder;
import org.spongepowered.configurate.CommentedConfigurationNode;

/**
 * One player's userdata file, parsed and mapped but not yet the record the server runs on.
 *
 * <p>A candidate is a read: the file is not written, moved aside or backed up, so a file the reader cannot use costs
 * the player nothing. The live record is replaced only by {@link UserData#applyCandidate(UserDataCandidate)}, called
 * on the server thread with a candidate that already went through the reader.</p>
 */
public final class UserDataCandidate {
    private final UserData data;
    private final CommentedConfigurationNode node;
    private final UserConfigHolder holder;

    /**
     * Builds a candidate. Only {@link UserData#readCandidate()} reads one, so this is public for that caller rather
     * than for general use.
     *
     * @param data the player whose record this candidate would replace
     * @param node the parsed file
     * @param holder the record the file maps onto
     */
    public UserDataCandidate(final UserData data, final CommentedConfigurationNode node,
                             final UserConfigHolder holder) {
        this.data = data;
        this.node = node;
        this.holder = holder;
    }

    /**
     * The player whose record this candidate would replace.
     *
     * @return the player's data
     */
    public UserData data() {
        return this.data;
    }

    /**
     * The parsed file, ready to become the player's record.
     *
     * @return the candidate node
     */
    public CommentedConfigurationNode node() {
        return this.node;
    }

    /**
     * The record the parsed file maps onto.
     *
     * @return the candidate holder
     */
    public UserConfigHolder holder() {
        return this.holder;
    }

    /**
     * Returns whether the file holds anything the running record does not, so a reload of an untouched file reports
     * nothing changed rather than claiming it moved a record.
     *
     * @return true when the parsed file differs from the live one
     */
    public boolean movesSomething() {
        return !this.node.equals(this.data.liveNode());
    }
}
