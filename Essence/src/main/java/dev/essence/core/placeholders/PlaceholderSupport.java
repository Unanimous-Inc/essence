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
package dev.essence.core.placeholders;

import dev.essence.core.Essence;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/**
 * Optional PlaceholderAPI bridge. All PAPI classes are reached reflectively so
 * the core plugin still loads on servers without PlaceholderAPI installed.
 */
public final class PlaceholderSupport {

    private static final String API = "me.clip.placeholderapi.PlaceholderAPI";
    private static final String EXPANSION = "dev.essence.core.placeholders.EssencePlaceholderExpansion";
    private static Boolean available;

    private PlaceholderSupport() {
    }

    /**
     * The reward placeholders: a player's daily streak, their vote count and whether their daily reward is ready.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the value, or null when the identifier names no reward placeholder
     */
    public static String reward(final Essence ess, final OfflinePlayer player, final String identifier) {
        final dev.essence.core.rewards.Rewards rewards = ess.getRewards();
        if (rewards == null || identifier == null) {
            return null;
        }
        final java.util.UUID id = player.getUniqueId();
        switch (identifier.toLowerCase(java.util.Locale.ENGLISH)) {
            case "daily_streak":
                return String.valueOf(rewards.get(id).getStreak());
            case "votes":
            case "vote_count":
                return String.valueOf(rewards.get(id).getVotes());
            case "daily_ready":
                return rewards.dailyCooldownRemaining(id) == 0L ? "true" : "false";
            default:
                return null;
        }
    }

    /**
     * The command-usage placeholder: how many times the player has run a command, or 0 when the cmdstats module is
     * off, the command has not been run, or the player's permissions do not include that command.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param command the command name
     * @return the player's run count
     */
    public static String commandUses(final Essence ess, final OfflinePlayer player, final String command) {
        if (ess == null || player == null || command == null) {
            return "0";
        }
        if (!ess.getModules().isEnabled(dev.essence.core.modules.CoreModule.CMDSTATS) || ess.getCmdStats() == null) {
            return "0";
        }
        final String name = command.toLowerCase(java.util.Locale.ENGLISH);
        final String node = "essence." + ("r".equals(name) ? "msg" : name);
        final org.bukkit.entity.Player online = player.isOnline() ? player.getPlayer() : null;
        if (online != null && !online.hasPermission(node)) {
            return "0";
        }
        return String.valueOf(ess.getCmdStats().playerUses(player.getUniqueId(), name));
    }

    /**
     * The ticket placeholders: how many tickets are still waiting for a staff member, zero while the module is off.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about, unused by the queue count but part of the seam
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the value, or null when the identifier names no ticket placeholder
     */
    public static String tickets(final Essence ess, final OfflinePlayer player, final String identifier) {
        if (identifier == null || !"tickets_open".equals(identifier.toLowerCase(java.util.Locale.ENGLISH))) {
            return null;
        }
        if (!ess.getModules().isEnabled(dev.essence.core.modules.CoreModule.TICKETS)) {
            return "0";
        }
        return String.valueOf(ess.getTickets().openCount());
    }

    /**
     * The report placeholders: how many reports are still waiting for a staff member.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about, unused by the queue count but part of the seam
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the value, or null when the identifier names no report placeholder
     */
    public static String reports(final Essence ess, final OfflinePlayer player, final String identifier) {
        final dev.essence.core.reports.Reports reports = ess.getReports();
        if (reports == null || identifier == null) {
            return null;
        }
        switch (identifier.toLowerCase(java.util.Locale.ENGLISH)) {
            case "reports_open":
                return String.valueOf(reports.openCount());
            default:
                return null;
        }
    }

    /**
     * The bank placeholders: a player's balance in one of the bank's currencies, named {@code bank_<currency>}.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the balance, or null when the identifier names no currency
     */
    public static String bank(final Essence ess, final OfflinePlayer player, final String identifier) {
        final dev.essence.core.banks.Banks banks = ess.getBanks();
        if (banks == null || identifier == null || !identifier.toLowerCase(java.util.Locale.ENGLISH).startsWith("bank_")) {
            return null;
        }
        final String currency = identifier.substring("bank_".length());
        if (banks.currency(currency) == null) {
            return null;
        }
        return banks.balance(player.getUniqueId(), currency).toPlainString();
    }

    public static boolean isAvailable() {
        if (available == null) {
            try {
                Class.forName(API);
                available = Boolean.TRUE;
            } catch (final Throwable ignored) {
                available = Boolean.FALSE;
            }
        }
        return available.booleanValue();
    }

    /** Replaces %placeholders% in text for the given player, if PAPI is present. */
    public static String setPlaceholders(final OfflinePlayer player, final String input) {
        if (!isAvailable() || input == null || input.indexOf('%') < 0) {
            return input;
        }
        try {
            final Method method = Class.forName(API).getMethod("setPlaceholders", OfflinePlayer.class, String.class);
            return (String) method.invoke(null, player, input);
        } catch (final Throwable ignored) {
            return input;
        }
    }

    /** Registers the Essence expansion when PlaceholderAPI is installed. */
    public static void register(final Essence ess) {
        if (!isAvailable()) {
            return;
        }
        try {
            final Class<?> type = Class.forName(EXPANSION);
            final Method method = type.getMethod("register", Plugin.class);
            method.invoke(null, ess);
            ess.getLogger().info("PlaceholderAPI support enabled.");
        } catch (final Throwable e) {
            ess.getLogger().warning("Unable to register Essence PlaceholderAPI expansion: " + e.getMessage());
        }
    }
}
