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
package dev.essence.core.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Definition of a single clickable command entry in an Essence menu. */
public final class GuiCommand {

    private final String id;
    private final String command;
    private final String category;
    private final List<String> arguments;
    private final String material;
    private final boolean confirm;
    private final String description;
    private final String permissionNode;

    GuiCommand(final String id, final String command, final String category, final String arguments,
               final String material, final boolean confirm, final String description, final String permissionNode) {
        this.id = id;
        // An id may contain a subcommand ("eco reset"); the Bukkit command is
        // only its first word, never the whole id.
        this.command = command == null || command.isEmpty() ? id.split(" ")[0] : command;
        this.category = category;
        this.arguments = parseArguments(arguments);
        this.material = material == null || material.isEmpty() ? category : material;
        this.confirm = confirm;
        this.description = description == null ? "" : description;
        this.permissionNode = permissionNode == null || permissionNode.isEmpty() ? null : permissionNode;
    }

    private static List<String> parseArguments(final String arguments) {
        if (arguments == null || arguments.trim().isEmpty()) {
            return Collections.emptyList();
        }
        final List<String> result = new ArrayList<>();
        for (final String part : arguments.trim().split(" ")) {
            if (!part.isEmpty()) {
                result.add(part);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** Unique id of this menu entry (may include a subcommand, e.g. "eco give"). */
    public String getId() {
        return id;
    }

    /** Actual Bukkit command to execute. */
    public String getCommand() {
        return command;
    }

    public String getCategory() {
        return category;
    }

    /**
     * Argument tokens. Literal tokens are used verbatim. Tokens in angle
     * brackets prompt the player for a value. Tokens in square brackets are
     * optional prompts (a blank answer omits the argument). {player} is
     * replaced with the player inspected in a player-detail menu.
     */
    public List<String> getArguments() {
        return arguments;
    }

    public String getMaterial() {
        return material;
    }

    public boolean isConfirm() {
        return confirm;
    }

    public String getDescription() {
        return description;
    }

    /**
     * The permission node the command gates this entry on, where that is narrower
     * than {@code essence.<command>}; null when the command's own node is the whole
     * gate. A sub-command node is stated here instead of being guessed from the id,
     * because an id is display text and need not spell its command.
     */
    public String getPermissionNode() {
        return permissionNode;
    }

    /** True if this entry needs at least one value typed by the player. */
    public boolean needsInput() {
        for (final String token : arguments) {
            if (isPrompt(token)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isPrompt(final String token) {
        return token.indexOf('<') >= 0 || token.indexOf('[') >= 0;
    }

    public static boolean isOptional(final String token) {
        return token.endsWith("]") && token.indexOf('[') >= 0;
    }

    /**
     * The name of the value being requested from the player. Prompts may have
     * a literal prefix, for example {@code c:<text>} for a sudo chat message.
     */
    public static String promptName(final String token) {
        final int start = token.indexOf('<');
        final int bracket = token.indexOf('[');
        final int index = start >= 0 ? start : bracket;
        if (index < 0 || index + 1 >= token.length()) {
            return "value";
        }
        final String raw = token.substring(index + 1, token.length() - 1);
        return raw.isEmpty() ? "value" : raw;
    }

    /** Literal characters placed before the prompt answer, e.g. "c:". */
    public static String promptPrefix(final String token) {
        final int start = token.indexOf('<');
        final int bracket = token.indexOf('[');
        final int index = start >= 0 ? start : bracket;
        return index > 0 ? token.substring(0, index) : "";
    }
}
