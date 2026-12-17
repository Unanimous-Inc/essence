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
import java.util.function.Predicate;

/**
 * Checks the bars in {@code bossbars.yml}.
 *
 * <p>{@code BossBars.reloadConfig} skips a bar whose {@code text} is empty and reads {@code colour} and {@code style}
 * without checking them, so a misspelled colour loads, is shown in the default colour and never says so. The write path
 * does check them ({@code checkStorable}), which is why a hand-edited file and a file the plugin wrote behave
 * differently - this holds both to the same rule.</p>
 *
 * <p>The known names belong to the server, not to this class, so they arrive as predicates and as the text that lists
 * them: {@code BossBars::isColour} and {@code BossBars.colours()} in production, a small set in a test. That keeps the
 * validator runnable without a running server.</p>
 */
public final class BossBarsValidator extends ConfigValidator {

    private final Predicate<String> knownColour;
    private final String colourNames;
    private final Predicate<String> knownStyle;
    private final String styleNames;

    /**
     * @param file the file as it should appear in every problem, e.g. {@code bossbars.yml}
     * @param knownColour whether the server knows a colour name
     * @param colourNames the colour names, as the report should list them
     * @param knownStyle whether the server knows a style name
     * @param styleNames the style names, as the report should list them
     */
    public BossBarsValidator(final String file, final Predicate<String> knownColour, final String colourNames,
                             final Predicate<String> knownStyle, final String styleNames) {
        super(file);
        this.knownColour = knownColour;
        this.colourNames = colourNames;
        this.knownStyle = knownStyle;
        this.styleNames = styleNames;
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode bars = section("bars", root.node("bars"));
        if (bars == null) {
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(bars).entrySet()) {
            final String path = "bars." + entry.getKey();
            final CommentedConfigurationNode bar = section(path, entry.getValue());
            if (bar == null) {
                continue;
            }
            final CommentedConfigurationNode text = bar.node("text");
            if (text.virtual()) {
                report(path + ".text", "the bar's text", "no value, so the bar is never shown");
            } else if (text.raw() instanceof String && ((String) text.raw()).isEmpty()) {
                report(path + ".text", "the bar's text", "an empty string, so the bar is never shown");
            } else {
                expectString(path + ".text", text, "the bar's text");
            }

            if (!bar.node("gradient").virtual()) {
                expectString(path + ".gradient", bar.node("gradient"), "a gradient to draw the text in, or nothing");
            }
            checkName(path + ".colour", bar.node("colour"), this.knownColour, "one of the bar colours", this.colourNames);
            checkName(path + ".style", bar.node("style"), this.knownStyle, "one of the bar styles", this.styleNames);
        }
    }

    /** Checks a colour or style name against the names the server knows, without needing the server to exist. */
    private void checkName(final String path, final CommentedConfigurationNode node,
                           final Predicate<String> known, final String expectation, final String names) {
        if (node.virtual()) {
            return;
        }
        expectString(path, node, expectation);
        final Object raw = node.raw();
        if (raw instanceof String && !known.test((String) raw)) {
            report(path, expectation + " (" + names + ")", "an unknown name (\"" + raw + "\")");
        }
    }
}
