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
package dev.essence.core.events;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One random event as defined in {@code events.yml}: what it drops, how it is announced, who is allowed to see the
 * announcement and the weight the automatic scheduler picks it with.
 */
public final class EssenceEvent {

    public enum Type {
        AIRDROP,
        METEOR
    }

    private final String id;
    private final Type type;
    private final boolean enabled;
    private final String permission;
    private final int weight;
    private final int radius;
    private final int fallSeconds;
    private final int despawnSeconds;
    private final String flareMessage;
    private final List<RewardEntry> rewards;

    public EssenceEvent(final String id, final Type type, final boolean enabled, final String permission,
                        final int weight, final int radius, final int fallSeconds, final int despawnSeconds,
                        final String flareMessage, final List<RewardEntry> rewards) {
        this.id = id;
        this.type = type;
        this.enabled = enabled;
        this.permission = permission == null ? "" : permission;
        this.weight = Math.max(1, weight);
        this.radius = Math.max(0, radius);
        this.fallSeconds = Math.max(0, fallSeconds);
        this.despawnSeconds = Math.max(1, despawnSeconds);
        this.flareMessage = flareMessage == null ? "" : flareMessage;
        this.rewards = Collections.unmodifiableList(rewards);
    }

    public String getId() {
        return this.id;
    }

    public Type getType() {
        return this.type;
    }

    public boolean isEnabled() {
        return this.enabled;
    }

    public String getPermission() {
        return this.permission;
    }

    public int getWeight() {
        return this.weight;
    }

    public int getRadius() {
        return this.radius;
    }

    public int getFallSeconds() {
        return this.fallSeconds;
    }

    public int getDespawnSeconds() {
        return this.despawnSeconds;
    }

    public String getFlareMessage() {
        return this.flareMessage;
    }

    public List<RewardEntry> getRewards() {
        return this.rewards;
    }

    /** Whether a player without any permission sees the flare, which is the case for an event with no node. */
    public boolean isOpen() {
        return this.permission.isEmpty();
    }

    /** Parses the shorthand {@code airdrop} / {@code meteor}, defaulting to an airdrop. */
    public static Type parseType(final String text) {
        if (text != null && "meteor".equals(text.toLowerCase(Locale.ENGLISH))) {
            return Type.METEOR;
        }
        return Type.AIRDROP;
    }
}
