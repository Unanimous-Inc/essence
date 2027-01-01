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
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Static catalogue of every Essence command exposed by the built-in menus.
 * Entries are grouped by category so each command appears in one place.
 */
public final class GuiCommandRegistry {

    public static final String ECONOMY = "economy";
    public static final String MODERATION = "moderation";
    public static final String TELEPORT = "teleport";
    public static final String ITEMS = "items";
    public static final String CHAT = "chat";
    public static final String UTILITIES = "utilities";
    public static final String WORLD = "world";
    public static final String FUN = "fun";
    public static final String ADMIN = "admin";

    /** Display order of the command categories. */
    public static final List<String> CATEGORIES = Collections.unmodifiableList(Arrays.asList(
            ECONOMY, MODERATION, TELEPORT, ITEMS, CHAT, UTILITIES, WORLD, FUN, ADMIN));

    /**
     * Entries whose command gates a permission node narrower than {@code essence.<command>},
     * as {@code entry-id|node}. The command refuses without that node, so the menu must not
     * offer the entry without it.
     */
    private static final String[] NODES = {"vote|essence.vote",
        "vote reset|essence.vote.admin",
        "time|essence.time.set",
        "exp|essence.exp.give",
        "warn list|essence.warn.list",
        "warn clear|essence.warn.clear",
        "player:mail send|essence.mail.send",
        "player:jail|essence.togglejail",
        // /unmute is an alias of /mute and the dispatcher gates it on essence.mute, so the catalogue row that states
        // no node of its own fell back to essence.unmute - a node no permission declares, which offered the entry
        // to nobody while /unmute answered a holder of essence.mute.
        "unmute|essence.mute",
        "player:unmute|essence.mute",
        "player:exp|essence.exp.give",
        // /ah browse shows every listing only to the auction-house use node, so the row gates on it rather than on
        // the dispatch node essence.ah.
        "ah browse|essence.auctionhouse.use",
        // /chestshop list shows every shop only to the chest-shop use node, so the row gates on it rather than on
        // the dispatch node essence.chestshop.
        "chestshop list|essence.chestshops.use",
        // The crates row runs /crates preview, which refuses anyone without the preview node even though the
        // dispatch node essence.crates admits the button.
        "crates|essence.crates.preview",
        // /pvp refuses anyone without the admin toggle node.
        "pvp|essence.pvp.admin",
        // /tax is an admin view, so it refuses anyone without the admin node.
        "tax|essence.tax.admin",
        // /reports only lists the queue for the list node; the dispatch node alone answers with its refusal.
        "reports|essence.reports.list",
        // /ticket create opens a ticket only under the create node.
        "ticket|essence.tickets.create",
        // /blocklog lookup and rollback each check a node of their own after the dispatch node.
        "blocklog lookup|essence.blocklog.lookup",
        "blocklog rollback|essence.blocklog.rollback",
        // /customenchants give hands out an enchanted book only under the enchants give node.
        "customenchants|essence.enchants.give",
        // /punishments reads a viewer's own history only under a view node, so the menu row needs one too.
        "punishments menu|essence.punishments.view",
        // /enderchest names a player, and refuses the name without the others node.
        "enderchest|essence.enderchest.others",
        // /tpo moves another player, which the command gates on the tp others node.
        "tpo|essence.tp.others",
        // /fireball with no type shoots a fireball, which the command gates on the fireball type node.
        "fireball|essence.fireball.fireball"
    };

    /**
     * Commands an addon plugin declares, as {@code command|plugin}. Dispatching one on a
     * server that has not enabled its addon does nothing, so the menu leaves it out.
     */
    private static final String[] ADDONS = {"discord|EssenceDiscord",
        "discordbroadcast|EssenceDiscord",
        "link|EssenceDiscord",
        "unlink|EssenceDiscord",
        "setxmpp|EssenceXMPP",
        "xmpp|EssenceXMPP",
        "xmppspy|EssenceXMPP"
    };

    /**
     * Entry format: id|arguments|command|material|confirm|description.
     * An empty command field falls back to the id; an empty material field
     * falls back to the category.
     * Lines beginning with @ start a new category.
     */
    private static final String[] TABLE = {"@economy",
        "balance",
        "balancetop",
        "pay|<player> <amount>",
        "paytoggle",
        "payconfirmtoggle",
        "bounty|<player> <amount>",
        "bounty list|list|bounty",
        "trade|<player>",
        "sell|<item/hand/all> [amount]",
        "worth|[item] [amount]",
        "setworth|<item> <price>",
        "eco give|give <player> <amount>|eco",
        "ah browse|browse|ah",
        "chestshop list|list|chestshop",
        "market|browse|market",
        "bank|balance",
        "warps browse|browse|warps",
        "punishments menu|menu|punishments",
        "eco take|take <player> <amount>|eco",
        "eco set|set <player> <amount>|eco",
        "eco reset|reset <player>|eco||true",
        "@moderation",
        "ban|<player> [reason]|||true",
        "banip|<player> [reason]|||true",
        "unban|<player>",
        "unbanip|<player>",
        "tempban|<player> <duration> [reason]|||true",
        "tempbanip|<player> <duration> [reason]|||true",
        "kick|<player> [reason]|||true",
        "kickall|[reason]|||true",
        "mute|<player> [duration] [reason]",
        "unmute|<player>",
        "death|status",
        "jails",
        "setjail|<jail>",
        "deljail|<jail>",
        "togglejail|<player>",
        "jailedplayers",
        "vanish|[player] [state]",
        "freeze|[player]",
        "anticheat|status",
        "god|[player]",
        "fly|[player]",
        "gamemode|<mode> [player]",
        "invsee|<player>",
        "enderchest|<player>",
        "clearinventory|[player]|||true",
        "clearinventoryconfirmtoggle",
        "backup",
        "sudo|<player> <text>",
        "sudo chat|<player> c:<text>",
        "sudo silent|-s <player> <text>",
        "x chat|<text>|x",
        "x forced chat|c:<text>|x",
        "x command|/<command>|x",
        "helpop|<text>",
        "socialspy",
        "ignore|<player>",
        "msgtoggle",
        "rtoggle",
        "tptoggle",
        "customtext|<chapter> [page]",
        "warn|<player> [reason]",
        "warn list|list <player>|warn",
        "warn clear|clear <player>|warn||true",
        "@teleport",
        "home",
        "sethome",
        "delhome|<home>|||true",
        "renamehome|<old> <new>",
        "warp|[warp]",
        "setwarp|<warp>",
        "delwarp|<warp>|||true",
        "warpinfo|<warp>",
        "tpa|<player>",
        "tpahere|<player>",
        "tpaccept",
        "tpdeny",
        "tpacancel",
        "tpaall",
        "tpauto",
        "tp|<player>",
        "tphere|<player>",
        "tpo|<player> <target>",
        "tpohere|<player>",
        "tpall",
        "tpoffline|<player>",
        "tppos|<x> <y> <z> [world]",
        "tpr",
        "settpr|<world> <center/minrange/maxrange> [value]",
        "top",
        "bottom",
        "back",
        "jump",
        "world|[world]",
        "@items",
        "kit|[kit]",
        "createkit|<name> <delay>",
        "delkit|<kit>|||true",
        "kitreset|<kit>|||true",
        "showkit|<kit>",
        "item|<item> [amount]",
        "itemdb|<item>",
        "itemname|<name>",
        "itemlore|add <text>",
        "itemfactory|",
        "give|<player> <item> [amount]",
        "more",
        "repair",
        "enchant|<enchantment> [level]",
        "potion|effect:<effect> power:<power> duration:<duration>",
        "firework|<power/fire/clear/effect>",
        "skull|<player>",
        "spawner|<entity>",
        "recipe|<item>",
        "powertool|[command]",
        "powertoollist",
        "powertooltoggle",
        "unlimited",
        "condense",
        "hat",
        "book",
        "anvil",
        "workbench",
        "cartographytable",
        "grindstone",
        "loom",
        "smithingtable",
        "stonecutter",
        "disposal",
        "editsign|<action> [line] [text]",
        "@chat",
        "afk|[message]",
        "channel|[name]",
        "broadcast|<text>",
        "broadcastworld|<world> <text>",
        "hud|status|hud",
        "bossbar set|set <id> <text>|bossbar",
        "bossbar remove|remove <id>|bossbar||true",
        "bossbar list|list|bossbar",
        "motd",
        "rules",
        "info",
        "help|[page]",
        "msg|<player> <text>",
        "r|<text>",
        "me|<text>",
        "nick|[player] <nickname>",
        "realname|<nickname>",
        "mail|<action> [player] [text]",
        "near|[radius]",
        "list",
        "ping|[text]",
        "seen|<player>",
        "whois|<player>",
        "playtime|[player]",
        "compass",
        "getpos|[player]",
        "depth",
        "gc",
        "hologram|list|hologram",
        "npc|list|npc",
        "stats|[player]|stats",
        "cmdstats|top|cmdstats",
        "ranks|[player]",
        "events|list|events",
        "worldspawn|info",
        "pvp|<world> <state>",
        "gamerule|<world> <rule> <value>",
        "daily",
        "votes|[player]",
        "vote|[top]",
        "vote reset|reset <player>",
        "claim list|list|claim",
        "claim wand|wand|claim",
        "report|<player> <reason>",
        "reports|list|reports",
        "ticket|create <message>",
        "tax",
        "blocklog lookup|lookup [player]|blocklog",
        "blocklog rollback|rollback <player> <minutes>|blocklog||true",
        "crates|preview <crate>",
        "customenchants|give <player> <enchant> [level]",
        "quests|[player]|quests",
        "achievements|[player]|achievements",
        "toggleshout",
        "@utilities",
        "exp|give <amount>",
        "feed|[player]",
        "heal|[player]",
        "rest",
        "speed|<speed>",
        "break",
        "burn|<player> <duration>",
        "ice|[player]",
        "ext|[player]",
        "remove|<mob/all> [radius]",
        "kill|<player>|||true",
        "spawnmob|<mob> [amount]",
        "tree",
        "bigtree",
        "@world",
        "time|<time>",
        "ptime|<time> [player]",
        "weather|<state> [duration]",
        "pweather|<state> [player]",
        "thunder|<true/false/duration>",
        "lightning|[player]",
        "@fun",
        "antioch|[message]",
        "beezooka",
        "fireball",
        "kittycannon",
        "nuke||||true",
        "suicide||||true",
        "nyan||essence nyan",
        "moo||essence moo",
        "@admin",
        "essence|[node]",
        "spawn|[player]",
        "setspawn",
        "link",
        "unlink",
        "discord",
        "discordbroadcast|<channel> <text>",
        "xmpp",
        "setxmpp",
        "xmppspy"
    };

    /** Actions shown on the player-detail menu. {player} is filled in by the menu. */
    public static final String[] PLAYER_ACTIONS = {"whois|{player}|whois",
        "seen|{player}|seen",
        "playtime|{player}|playtime",
        "getpos|{player}|getpos",
        "balance|{player}|balance",
        "pay|{player} <amount>|pay",
        "eco give|give {player} <amount>|eco",
        "eco take|take {player} <amount>|eco",
        "invsee|{player}|invsee",
        "enderchest|{player}|enderchest",
        "clearinventory|{player}|clearinventory||true",
        "tphere|{player}|tphere",
        "tp|{player}|tp",
        "gamemode|<mode> {player}|gamemode",
        "heal|{player}|heal",
        "feed|{player}|feed",
        "exp|give {player} <amount>|exp",
        "warn|{player} [reason]|warn",
        "mute|{player} [duration] [reason]|mute",
        "unmute|{player}|unmute",
        "togglejail|{player}|togglejail",
        "jail|{player} <jail>|togglejail",
        "kick|{player} [reason]|kick||true",
        "ban|{player} [reason]|ban||true",
        "tempban|{player} <duration> [reason]|tempban||true",
        "kill|{player}|kill||true",
        "sudo|{player} <text>|sudo",
        "sudo chat|{player} c:<text>|sudo",
        "sudo silent|-s {player} <text>|sudo",
        "mail send|send {player} <text>|mail"
    };

    /**
     * Actions shown on a home's detail screen. {target} is the home the screen
     * was opened for; the trailing field is the node the command itself checks,
     * so the screen and the command agree on who may act.
     */
    public static final String[] HOME_DETAIL_ACTIONS = {"teleport|{target}|home||false||essence.home",
        "set|{target}|sethome||false||essence.sethome",
        "rename|{target} <name>|renamehome||false||essence.renamehome",
        "delete|{target}|delhome||true||essence.delhome"
    };

    /**
     * Actions shown on a player's economy screen. {target} is the player the screen was opened for,
     * and the trailing field names the node /eco itself is authorized on, so the screen and the
     * command agree on who may act.
     */
    public static final String[] ECONOMY_DETAIL_ACTIONS = {"give|give {target} <amount>|eco||false||essence.eco",
        "take|take {target} <amount>|eco||false||essence.eco",
        "set|set {target} <amount>|eco||false||essence.eco"
    };

    /** Actions shown on a warp's detail screen. */
    public static final String[] WARP_DETAIL_ACTIONS = {"teleport|{target}|warp||false||essence.warp",
        "info|{target}|warpinfo||false||essence.warpinfo",
        "set|{target}|setwarp||false||essence.setwarp",
        "delete|{target}|delwarp||true||essence.delwarp"
    };

    /** Actions shown on a kit's detail screen. */
    public static final String[] KIT_DETAIL_ACTIONS = {"claim|{target}|kit||false||essence.kit",
        "preview|{target}|showkit||false||essence.showkit",
        "reset|{target}|kitreset||false||essence.kitreset",
        "delete|{target}|delkit||true||essence.delkit"
    };

    /** The action the kits screen itself offers: build a kit from this inventory. */
    public static final String[] KIT_SCREEN_ACTIONS = {"create|<name> <delay>|createkit||false||essence.createkit"};

    /**
     * Actions shown on the experience screen. Each row names the sub-command {@code /exp} reads first, then the
     * amount: {@code /exp <amount>} is not a form the command takes, and answers with its usage line.
     */
    public static final String[] EXP_ACTIONS = {"show||exp|EXPERIENCE_BOTTLE|false||essence.exp",
        "give|give <amount>|exp||false||essence.exp.give",
        "take|take <amount>|exp||false||essence.exp.take",
        "set|set <amount>|exp||false||essence.exp.set",
        "reset||exp reset||true||essence.exp.reset"
    };

    /** Actions shown on one player's warning list. */
    public static final String[] WARNINGS_DETAIL_ACTIONS = {"add|{target} <reason>|warn||false||essence.warn",
        "list|list {target}|warn||false||essence.warn.list",
        "clear|clear {target}|warn||true||essence.warn.clear"
    };

    /**
     * Actions shown on one message. The delete names the row it was opened on with {@code {entry}}, which is the
     * position {@code /mail clear <n>} takes, so the argument the screen sends is the argument the command reads.
     */
    public static final String[] MAIL_DETAIL_ACTIONS = {"read|read|mail|BOOK|false||essence.mail",
        "delete|clear {entry}|mail|BARRIER|true||essence.mail",
        "clear|clear|mail|CAULDRON|true||essence.mail"
    };

    /** Actions shown on a jail's detail screen. */
    public static final String[] JAIL_DETAIL_ACTIONS = {"set|{target}|setjail||false||essence.setjail",
        "delete|{target}|deljail||true||essence.deljail"
    };

    /** The viewer's own toggles, each gated on the node its command checks. */
    public static final String[] SETTINGS_ACTIONS = {"paytoggle||paytoggle|GOLD_INGOT|false||essence.paytoggle",
        "payconfirmtoggle||payconfirmtoggle|EMERALD|false||essence.payconfirmtoggle",
        "msgtoggle||msgtoggle|PAPER|false||essence.msgtoggle",
        "tptoggle||tptoggle|ENDER_PEARL|false||essence.tptoggle",
        "rtoggle||rtoggle|ARROW|false||essence.rtoggle",
        "socialspy||socialspy|SPYGLASS|false||essence.socialspy",
        "toggleshout||toggleshout|NOTE_BLOCK|false||essence.toggleshout",
        "ignore||ignore|GRAY_DYE|false||essence.ignore"
    };

    private static final Map<String, GuiCommand> BY_ID = new LinkedHashMap<>();
    private static final Map<String, List<GuiCommand>> BY_CATEGORY = new LinkedHashMap<>();
    private static final Map<String, List<GuiCommand>> BY_SCREEN = new LinkedHashMap<>();
    private static final Set<String> COMMANDS = new LinkedHashSet<>();
    private static final Map<String, String> NODE_BY_ID = new LinkedHashMap<>();
    private static final Map<String, String> PLUGIN_BY_COMMAND = new LinkedHashMap<>();
    private static final List<String> RAW_ROWS = new ArrayList<>();

    static {
        for (final String raw : NODES) {
            final String[] fields = raw.split("\\|", -1);
            NODE_BY_ID.put(field(fields, 0), field(fields, 1));
        }
        for (final String raw : ADDONS) {
            final String[] fields = raw.split("\\|", -1);
            PLUGIN_BY_COMMAND.put(field(fields, 0), field(fields, 1));
        }
        String category = ECONOMY;
        for (final String raw : TABLE) {
            final String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("@")) {
                category = line.substring(1);
                BY_CATEGORY.put(category, new ArrayList<GuiCommand>());
                continue;
            }
            RAW_ROWS.add(line);
            final String[] fields = line.split("\\|", -1);
            final String id = field(fields, 0);
            final String arguments = field(fields, 1);
            final String command = field(fields, 2);
            final String material = field(fields, 3);
            final boolean confirm = "true".equalsIgnoreCase(field(fields, 4));
            final String description = field(fields, 5);
            final GuiCommand entry = new GuiCommand(id, command, category, arguments, material, confirm, description,
                    NODE_BY_ID.get(id));
            BY_ID.put(id, entry);
            BY_CATEGORY.get(category).add(entry);
            COMMANDS.add(entry.getCommand().toLowerCase(Locale.ENGLISH));
        }
        for (final String raw : PLAYER_ACTIONS) {
            RAW_ROWS.add(raw);
            final String[] fields = raw.split("\\|", -1);
            final String id = field(fields, 0);
            final GuiCommand entry = new GuiCommand(id, field(fields, 2), "player", field(fields, 1),
                    field(fields, 3), "true".equalsIgnoreCase(field(fields, 4)), field(fields, 5),
                    NODE_BY_ID.get("player:" + id));
            BY_ID.put("player:" + id, entry);
            COMMANDS.add(entry.getCommand().toLowerCase(Locale.ENGLISH));
        }
        screen("home-detail", HOME_DETAIL_ACTIONS);
        screen("warp-detail", WARP_DETAIL_ACTIONS);
        screen("economy-detail", ECONOMY_DETAIL_ACTIONS);
        screen("kit-detail", KIT_DETAIL_ACTIONS);
        screen("kit-screen", KIT_SCREEN_ACTIONS);
        screen("exp", EXP_ACTIONS);
        screen("jail-detail", JAIL_DETAIL_ACTIONS);
        screen("settings", SETTINGS_ACTIONS);
        screen("warnings-detail", WARNINGS_DETAIL_ACTIONS);
        screen("mail-detail", MAIL_DETAIL_ACTIONS);
    }

    private static void screen(final String screen, final String[] actions) {
        final List<GuiCommand> entries = new ArrayList<>();
        for (final String raw : actions) {
            RAW_ROWS.add(raw);
            final GuiCommand entry = screenAction(screen, raw);
            BY_ID.put(screen + ":" + entry.getId(), entry);
            entries.add(entry);
            COMMANDS.add(entry.getCommand().toLowerCase(Locale.ENGLISH));
        }
        BY_SCREEN.put(screen, entries);
    }

    /**
     * Builds one screen action, refusing a row that cannot name its node.
     *
     * <p>A row is {@code id|arguments|command|material|confirm|description|permission}. A row with
     * the wrong number of fields shifts every field after the mistake, and a row with an empty
     * permission silently falls back to the node derived from its command — the screen then lists
     * an entry whose click refuses. Both are refused here, where the table is built, rather than
     * being discovered on a live server.
     */
    static GuiCommand screenAction(final String screen, final String raw) {
        final String[] fields = raw.split("\\|", -1);
        if (fields.length != SCREEN_ACTION_FIELDS) {
            throw new IllegalArgumentException("screen '" + screen + "' action '" + raw + "' has "
                    + fields.length + " fields, not " + SCREEN_ACTION_FIELDS);
        }
        final String permission = fields[6].trim();
        if (permission.isEmpty()) {
            throw new IllegalArgumentException("screen '" + screen + "' action '" + raw
                    + "' names no permission node");
        }
        return new GuiCommand(fields[0], fields[2], screen, fields[1], fields[3],
                "true".equalsIgnoreCase(fields[4]), fields[5], permission);
    }

    /** The fields one screen action names: id, arguments, command, material, confirm, description, node. */
    private static final int SCREEN_ACTION_FIELDS = 7;

    private static String field(final String[] fields, final int index) {
        return index < fields.length ? fields[index] : "";
    }

    private GuiCommandRegistry() {
    }

    public static GuiCommand get(final String id) {
        return BY_ID.get(id);
    }

    public static List<GuiCommand> forCategory(final String category) {
        final List<GuiCommand> entries = BY_CATEGORY.get(category);
        return entries == null ? Collections.<GuiCommand>emptyList() : Collections.unmodifiableList(entries);
    }

    /**
     * Every raw row string the registry is built from, before the {@code |} split. A guard that checks how a row
     * spells its prompt has to read the row itself: after the split, a misplaced separator has already moved the
     * rest of the prompt into another field.
     */
    public static List<String> rawRows() {
        return Collections.unmodifiableList(new ArrayList<>(RAW_ROWS));
    }

    public static List<GuiCommand> all() {
        return Collections.unmodifiableList(new ArrayList<>(BY_ID.values()));
    }

    /** Every Bukkit command name reachable from the menus. */
    public static Set<String> commands() {
        return Collections.unmodifiableSet(COMMANDS);
    }

    public static boolean isCategory(final String category) {
        return BY_CATEGORY.containsKey(category);
    }

    /** The addon plugin this entry's command needs enabled, or null for a core command. */
    public static String requiredPlugin(final GuiCommand command) {
        return command == null ? null : PLUGIN_BY_COMMAND.get(command.getCommand());
    }

    /** Entries of a detail screen, e.g. {@code home-detail}. */
    public static List<GuiCommand> forScreen(final String screen) {
        final List<GuiCommand> entries = BY_SCREEN.get(screen);
        return entries == null ? Collections.<GuiCommand>emptyList() : Collections.unmodifiableList(entries);
    }
}
