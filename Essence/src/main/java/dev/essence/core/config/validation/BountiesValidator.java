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
package dev.essence.core.config.validation;

import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.Map;

/**
 * Checks the stored pools in {@code bounties.yml}.
 *
 * <p>{@code Bounties.reloadConfig} keeps a pool only when its {@code total} is greater than zero, and money is taken
 * from the player who places the bounty when it is placed and written back through {@code blockingSave}. A pool whose
 * {@code total} is missing or unreadable is therefore not a display problem: the money is gone from the economy and the
 * kill that should have paid it pays nothing, with no line in the log.</p>
 */
public final class BountiesValidator extends ConfigValidator {

    /**
     * A validator over {@code bounties.yml}.
     */
    public BountiesValidator() {
        super("bounties.yml");
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode bounties = section("bounties", root.node("bounties"));
        if (bounties == null) {
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(bounties).entrySet()) {
            final String path = "bounties." + entry.getKey();
            final CommentedConfigurationNode bounty = section(path, entry.getValue());
            if (bounty == null) {
                continue;
            }
            final CommentedConfigurationNode total = bounty.node("total");
            expectNonNegativeNumber(path + ".total", total, "the pool placed on this player (a number above zero)");
            if (total.raw() instanceof Number && ((Number) total.raw()).doubleValue() == 0d) {
                report(path + ".total", "the pool placed on this player (a number above zero)",
                        "zero, so the money this pool holds is dropped at load");
            }
        }
    }
}
