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
package dev.essence.core.modules;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Every feature module the core plugin bakes in, with the config id it is toggled by and the commands it owns.
 *
 * <p>Each module corresponds to one entry under {@code modules:} in {@code config.yml}. The commands listed here are
 * the ones that stop working while the module is off; listeners and scheduled tasks are gated by the same id in
 * {@code Essence}. The plugin-wide plumbing ({@code /essence}, permissions, user storage and the update, metrics and
 * crash-reporting switches that have their own top-level config keys) is not a module and cannot be disabled.</p>
 */
public enum CoreModule implements FeatureModule {
    HOMES("homes", "home", "sethome", "delhome", "renamehome"),
    WARPS("warps", "warp", "setwarp", "delwarp", "warpinfo", "warps"),
    SPAWN("spawn", "spawn", "setspawn"),
    KITS("kits", "kit", "createkit", "delkit", "showkit", "kitreset"),
    TELEPORT("teleport", "back", "tp", "tpa", "tpahere", "tpaccept", "tpdeny", "tpacancel", "tpaall", "tpall",
            "tpauto", "tptoggle", "tphere", "tpo", "tpohere", "tpoffline", "tppos", "top", "bottom", "jump", "near"),
    RANDOM_TELEPORT("random-teleport", "tpr", "settpr"),
    ECONOMY("economy", "balance", "balancetop", "pay", "paytoggle", "payconfirmtoggle", "eco"),
    AUCTION_HOUSE("auction-house", "ah"),
    CHEST_SHOPS("chest-shops", "chestshop"),
    MARKET("market", "market"),
    PUNISHMENTS("punishments", "punishments"),
    MOBSTACK("mobstack"),
    WORTH("worth", "worth", "sell", "setworth"),
    BOUNTIES("bounties", "bounty"),
    TRADE("trade", "trade"),
    BOSSBAR("bossbar", "bossbar"),
    HUD("hud", "hud"),
    JAILS("jails", "jails", "setjail", "deljail", "togglejail", "jailedplayers"),
    WARNINGS("warnings", "warn"),
    MODERATION("moderation", "ban", "banip", "tempban", "tempbanip", "unban", "unbanip", "kick", "kickall", "mute",
            "sudo", "socialspy", "vanish"),
    ANTICHEAT("anticheat", "freeze", "anticheat"),
    CHAT("chat", "broadcast", "broadcastworld", "me", "msg", "r", "rtoggle", "ignore", "msgtoggle", "helpop",
            "toggleshout", "x", "customtext"),
    MAIL("mail", "mail"),
    AFK("afk", "afk"),
    BACKUP("backup", "backup"),
    WORLDS("worlds", "world"),
    SIGNS("signs", "editsign"),
    ITEMS("items", "give", "item", "itemdb", "itemname", "itemlore", "enchant", "more", "repair", "condense",
            "remove", "unlimited", "skull", "firework", "potion", "book", "recipe", "clearinventory",
            "clearinventoryconfirmtoggle", "invsee", "enderchest", "hat", "disposal", "powertool", "powertoollist",
            "powertooltoggle", "itemfactory"),
    MOBS("mobs", "spawnmob", "spawner"),
    UTILITIES("utilities", "anvil", "cartographytable", "grindstone", "loom", "smithingtable", "stonecutter",
            "workbench", "heal", "feed", "ext", "rest", "gamemode", "god", "fly", "speed", "time", "ptime", "pweather",
            "weather", "exp", "playtime", "seen", "whois", "list", "ping", "gc", "getpos", "compass", "depth", "nick",
            "realname"),
    FUN("fun", "antioch", "beezooka", "bigtree", "break", "fireball", "ice", "kittycannon", "lightning", "nuke",
            "thunder", "suicide", "tree", "kill", "burn"),
    HELP("help", "help", "info", "motd", "rules"),
    CHANNELS("channels", "channel"),
    HOLOGRAMS("holograms", "hologram"),
    NPCS("npcs", "npc"),
    STATS("stats", "stats"),
    CMDSTATS("cmdstats", "cmdstats"),
    REWARDS("rewards", "daily", "votes"),
    VOTING("voting", "vote"),
    BANKS("banks", "bank"),
    CLAIMS("claims", "claim"),
    REPORTS("reports", "report", "reports"),
    TICKETS("tickets", "ticket"),
    TAXING("taxing", "tax"),
    CRATES("crates", "crates"),
    EVENTS("events", "events"),
    PERWORLD("perworld", "worldspawn", "gamerule"),
    PVP("pvp", "pvp"),
    ENCHANTS("enchants", "customenchants"),
    TIMEDRANKS("timedranks", "ranks"),
    DEATH("death", "death"),
    BLOCKLOG("blocklog", "blocklog"),
    QUESTS("quests", "quests", "achievements"),
    STATUSAPI("statusapi"),
    GUI("gui"),
    SELECTORS("selectors"),
    PROTECT("protect"),
    ANTIBUILD("antibuild"),
    GEOIP("geoip");

    private final String id;
    private final List<String> commands;

    CoreModule(final String id, final String... commands) {
        this.id = id;
        this.commands = Collections.unmodifiableList(Arrays.asList(commands));
    }

    @Override
    public String id() {
        return this.id;
    }

    @Override
    public List<String> commands() {
        return this.commands;
    }
}
