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
package dev.essence.api.v2.services;

import org.bukkit.Difficulty;
import org.bukkit.GameMode;

/**
 * The settings one world's entry names, with "unchanged" spelled as an absent value rather than as a value.
 *
 * <p>The distinction matters: a server that never opened {@code worlds.yml} must keep the difficulty, the view
 * distance and the pvp flag the server operator set on that world, so nothing here carries a default value a caller
 * could mistake for an instruction. A null {@link #gamemode()}, a null {@link #difficulty()}, a null {@link #pvp()},
 * a {@link #viewDistance()} of {@code -1} and a null {@link #spawn()} each mean "leave that alone".</p>
 *
 * <p>The gamemode is the exception to world state: it is player state, so a world naming one changes nobody's play
 * unless {@link #gamemodeEnforced()} is true. That switch is what keeps an upgrade that already carried a
 * {@code gamemode} value from silently rewriting how players play.</p>
 */
public final class WorldSettings {

    /** Settings that change nothing, which is what a world with no entry, or a file with no such value, answers. */
    public static final WorldSettings UNCHANGED = new WorldSettings(null, null, null, -1, null);

    private final GameMode gamemode;
    private final boolean gamemodeEnforced;
    private final Difficulty difficulty;
    private final Boolean pvp;
    private final int viewDistance;
    private final WorldSpawn spawn;

    /**
     * Describes the settings named for one world.
     *
     * @param gamemode the forced gamemode, or null to leave the player's own
     * @param difficulty the world difficulty, or null to leave it alone
     * @param pvp whether players may fight each other, or null to leave it alone
     * @param viewDistance the view distance in chunks, or -1 to leave it alone
     * @param spawn the world's spawn point, or null to leave it alone
     */
    public WorldSettings(final GameMode gamemode, final Difficulty difficulty, final Boolean pvp, final int viewDistance,
                          final WorldSpawn spawn) {
        this(gamemode, false, difficulty, pvp, viewDistance, spawn);
    }

    /**
     * Describes the settings named for one world, including whether its gamemode is enforced on the players in it.
     *
     * @param gamemode the gamemode players are given, or null when the file does not name one
     * @param gamemodeEnforced whether entering the world sets that gamemode, which is off unless the file says so
     * @param difficulty the world difficulty, or null to leave it alone
     * @param pvp whether players may fight each other, or null to leave it alone
     * @param viewDistance the view distance in chunks, or -1 to leave it alone
     * @param spawn the world's spawn point, or null to leave it alone
     */
    public WorldSettings(final GameMode gamemode, final boolean gamemodeEnforced, final Difficulty difficulty,
                         final Boolean pvp, final int viewDistance, final WorldSpawn spawn) {
        this.gamemode = gamemode;
        this.gamemodeEnforced = gamemodeEnforced;
        this.difficulty = difficulty;
        this.pvp = pvp;
        this.viewDistance = viewDistance;
        this.spawn = spawn;
    }

    /**
     * Gets the gamemode this world forces on the players in it.
     *
     * @return the gamemode, or null when the file does not name one
     */
    public GameMode gamemode() {
        return this.gamemode;
    }

    /**
     * Returns whether entering this world sets the player's gamemode.
     *
     * @return true only when the file names a gamemode and switches enforcement on; false by default, because a
     *     server that starts changing how players play without being asked to is a surprise, not a feature
     */
    public boolean gamemodeEnforced() {
        return this.gamemodeEnforced;
    }

    /**
     * Gets the difficulty this world is set to.
     *
     * @return the difficulty, or null when the file does not name one
     */
    public Difficulty difficulty() {
        return this.difficulty;
    }

    /**
     * Gets whether players may fight each other in this world.
     *
     * @return true or false as the file says, or null when it does not say
     */
    public Boolean pvp() {
        return this.pvp;
    }

    /**
     * Gets the view distance this world is set to.
     *
     * @return the view distance in chunks, or -1 when the file does not name one
     */
    public int viewDistance() {
        return this.viewDistance;
    }

    /**
     * Gets the spawn point this world is set to.
     *
     * @return the spawn point, or null when the file does not name one
     */
    public WorldSpawn spawn() {
        return this.spawn;
    }

    /**
     * Returns whether every value here is "unchanged", so applying these settings would change nothing.
     *
     * @return true when the file names no setting for this world
     */
    public boolean isUnchanged() {
        return this.gamemode == null && !this.gamemodeEnforced && this.difficulty == null && this.pvp == null
                && this.viewDistance < 0 && this.spawn == null;
    }

    @Override
    public String toString() {
        return "WorldSettings{gamemode=" + this.gamemode + ", gamemode-enforced=" + this.gamemodeEnforced
                + ", difficulty=" + this.difficulty + ", pvp=" + this.pvp + ", view-distance=" + this.viewDistance
                + ", spawn=" + this.spawn + '}';
    }
}
