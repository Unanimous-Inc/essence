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
package dev.essence.core.perworld;

import org.bukkit.GameRule;
import org.bukkit.World;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The game rules {@code /gamerule} is allowed to change: a fixed list of boolean rules, so an unknown name or a value
 * that is not {@code true}/{@code false} is refused instead of reaching the world.
 */
public final class GameRules {

    private static final Map<String, GameRule<Boolean>> RULES = build();

    private GameRules() {
    }

    private static Map<String, GameRule<Boolean>> build() {
        final Map<String, GameRule<Boolean>> rules = new LinkedHashMap<>();
        rules.put("dodaylightcycle", GameRule.DO_DAYLIGHT_CYCLE);
        rules.put("doweathercycle", GameRule.DO_WEATHER_CYCLE);
        rules.put("domobspawning", GameRule.DO_MOB_SPAWNING);
        rules.put("dofiretick", GameRule.DO_FIRE_TICK);
        rules.put("dotiledrops", GameRule.DO_TILE_DROPS);
        rules.put("doentitydrops", GameRule.DO_ENTITY_DROPS);
        rules.put("naturalregeneration", GameRule.NATURAL_REGENERATION);
        rules.put("keepinventory", GameRule.KEEP_INVENTORY);
        rules.put("mobgriefing", GameRule.MOB_GRIEFING);
        rules.put("pvp", GameRule.PVP);
        rules.put("doimmediaterespawn", GameRule.DO_IMMEDIATE_RESPAWN);
        rules.put("falldamage", GameRule.FALL_DAMAGE);
        rules.put("disableraids", GameRule.DISABLE_RAIDS);
        rules.put("announceadvancements", GameRule.ANNOUNCE_ADVANCEMENTS);
        rules.put("commandblockoutput", GameRule.COMMAND_BLOCK_OUTPUT);
        rules.put("logadmincommands", GameRule.LOG_ADMIN_COMMANDS);
        rules.put("sendcommandfeedback", GameRule.SEND_COMMAND_FEEDBACK);
        rules.put("spectatorsgeneratechunks", GameRule.SPECTATORS_GENERATE_CHUNKS);
        rules.put("dolimitedcrafting", GameRule.DO_LIMITED_CRAFTING);
        rules.put("watersourceconversion", GameRule.WATER_SOURCE_CONVERSION);
        rules.put("lavasourceconversion", GameRule.LAVA_SOURCE_CONVERSION);
        return Collections.unmodifiableMap(rules);
    }

    /** The canonical names of every rule this command accepts. */
    public static List<String> names() {
        return new java.util.ArrayList<>(RULES.keySet());
    }

    /** Whether a rule name, in any case, is on the whitelist. */
    public static boolean isKnown(final String name) {
        return name != null && RULES.containsKey(name.toLowerCase(Locale.ENGLISH));
    }

    /**
     * Applies a value to a world's rule.
     *
     * @param world the world
     * @param name  the rule name
     * @param value the requested value, true or false in any case
     * @return true when the rule was applied, false when the name is unknown or the value is not a boolean
     */
    public static boolean apply(final World world, final String name, final String value) {
        final GameRule<Boolean> rule = name == null ? null : RULES.get(name.toLowerCase(Locale.ENGLISH));
        if (rule == null) {
            return false;
        }
        final Boolean parsed;
        if ("true".equalsIgnoreCase(value)) {
            parsed = Boolean.TRUE;
        } else if ("false".equalsIgnoreCase(value)) {
            parsed = Boolean.FALSE;
        } else {
            return false;
        }
        world.setGameRule(rule, parsed);
        return true;
    }

    /** The current value of a whitelisted rule in a world, or null when the rule is unknown. */
    public static Boolean current(final World world, final String name) {
        final GameRule<Boolean> rule = name == null ? null : RULES.get(name.toLowerCase(Locale.ENGLISH));
        return rule == null ? null : world.getGameRuleValue(rule);
    }
}
