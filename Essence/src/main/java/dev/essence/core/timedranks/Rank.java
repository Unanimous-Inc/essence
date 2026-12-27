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
package dev.essence.core.timedranks;

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;

/**
 * One timed rank as defined in {@code timedranks.yml}: the permission node it stands for, how long it lasts when no
 * duration is given, and the price a player pays to buy it.
 */
public final class Rank {

    private final String id;
    private final String permission;
    private final long durationMillis;
    private final BigDecimal price;

    public Rank(final String id, final String permission, final long durationMillis, final BigDecimal price) {
        this.id = id;
        this.permission = permission;
        this.durationMillis = Math.max(0L, durationMillis);
        this.price = price == null ? BigDecimal.ZERO : price;
    }

    public String getId() {
        return this.id;
    }

    public String getPermission() {
        return this.permission;
    }

    public long getDurationMillis() {
        return this.durationMillis;
    }

    public BigDecimal getPrice() {
        return this.price;
    }

    /** The default duration in whole hours, for the rank listing. */
    public long getDurationHours() {
        return TimeUnit.MILLISECONDS.toHours(this.durationMillis);
    }

    public boolean isFree() {
        return this.price.signum() <= 0;
    }
}
