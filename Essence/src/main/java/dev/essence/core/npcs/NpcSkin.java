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
package dev.essence.core.npcs;

/**
 * The skin a player-shaped NPC wears: the player name it came from and the signed texture the client needs to draw it.
 *
 * <p>The value and signature are what Minecraft's texture property carries. A definition can store them directly
 * ({@code skin-value} / {@code skin-signature} in {@code npcs.yml}) for a name the Mojang profile API cannot answer,
 * or leave them empty for a {@code skin: <player>} name the plugin resolves.</p>
 */
public final class NpcSkin {

    private final String name;
    private final String value;
    private final String signature;

    /**
     * Builds one skin.
     *
     * @param name the player name the skin came from, or an empty string for a texture given without one
     * @param value the texture value, or an empty string when only a name is known
     * @param signature the texture signature, or an empty string when none was given
     */
    public NpcSkin(final String name, final String value, final String signature) {
        this.name = name == null ? "" : name.trim();
        this.value = value == null ? "" : value.trim();
        this.signature = signature == null ? "" : signature.trim();
    }

    /** The player name the skin came from, or an empty string. */
    public String getName() {
        return this.name;
    }

    /** The texture value, or an empty string when it has not been resolved yet. */
    public String getValue() {
        return this.value;
    }

    /** The texture signature, or an empty string. */
    public String getSignature() {
        return this.signature;
    }

    /** Whether the signed texture is present, so a player-shaped entity can be built from it. */
    public boolean hasTexture() {
        return !this.value.isEmpty();
    }

    /** Whether this names no skin at all. */
    public boolean isEmpty() {
        return this.name.isEmpty() && this.value.isEmpty();
    }
}
