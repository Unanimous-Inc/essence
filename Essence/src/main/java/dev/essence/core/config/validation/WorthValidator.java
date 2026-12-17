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
 * Checks the prices in {@code worth.yml}.
 *
 * <p>{@code Worth.unwrap} reads a price as a decimal and treats anything else - a word, a section where a number
 * belongs - as "no price", so a typo does not fail at load: the item simply cannot be sold, and the player is told it
 * is worth nothing. A negative price is the same sentence in the source, {@code -1} being the value that means "unset",
 * so it is reported here rather than quietly making an item unsellable.</p>
 *
 * <p>The data-value form the file uses for pre-flattening servers ({@code wool: {0: 5, 14: 20}}) is a section of
 * prices, and every one of its entries is checked the same way.</p>
 */
public final class WorthValidator extends ConfigValidator {

    /**
     * A validator over {@code worth.yml}.
     */
    public WorthValidator() {
        super("worth.yml");
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode worth = section("worth", root.node("worth"));
        if (worth == null) {
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(worth).entrySet()) {
            final String path = "worth." + entry.getKey();
            final CommentedConfigurationNode price = entry.getValue();
            if (price.isMap()) {
                for (final Map.Entry<Object, ? extends CommentedConfigurationNode> dataValue : entries(price).entrySet()) {
                    checkPrice(path + "." + dataValue.getKey(), dataValue.getValue());
                }
            } else {
                checkPrice(path, price);
            }
        }
    }

    /** Checks one price node, which has to be a number of zero or more. */
    private void checkPrice(final String path, final CommentedConfigurationNode price) {
        expectNonNegativeNumber(path, price, "a price of zero or more");
    }
}
