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

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.api.v2.services.WorldEntry;
import dev.essence.api.v2.services.WorldSpawn;
import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.Kit;
import dev.essence.core.Warps;
import dev.essence.core.User;
import dev.essence.core.warps.WarpCategories;
import dev.essence.core.Warnings;
import dev.essence.core.commands.PlayerNotFoundException;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.holograms.Hologram;
import dev.essence.core.holograms.Holograms;
import dev.essence.core.npcs.Npc;
import dev.essence.core.npcs.Npcs;
import dev.essence.core.config.edit.ConfigDocument;
import dev.essence.core.config.reload.ConfigReloadService;
import dev.essence.core.modules.FeatureModule;
import dev.essence.core.quests.Quest;
import dev.essence.core.config.reload.ReloadReport;
import dev.essence.core.placeholders.PlaceholderSupport;
import dev.essence.core.punishments.PunishmentVisibility;
import dev.essence.core.reports.Reports;
import dev.essence.core.tickets.Tickets;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import net.kyori.adventure.text.Component;
import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.scheduler.BukkitTask;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Builds and handles the built-in Essence menus. */
public final class MenuManager {

    private static final List<String> MAIN_ENTRIES = Arrays.asList(
            "homes", "warps", "kits", "teleport", "economy", "moderation", "worlds",
            "info", "exp", "commands", "warnings", "mail", "settings", "quests", "modules", "rewards", "reports",
            "tickets", "staff");
    /** The reward payouts the rewards screen edits, each a config path under {@code rewards:}. */
    private static final List<String> REWARD_SETTINGS = Collections.unmodifiableList(Arrays.asList(
            "rewards.daily.money-per-day", "rewards.daily.max-streak-days", "rewards.daily.cooldown-hours",
            "rewards.daily.grace-hours", "rewards.vote.money", "rewards.vote.leaderboard-size"));
    private static final List<String> PLAYER_ACTION_IDS = Arrays.asList(
            "whois", "seen", "playtime", "getpos", "balance", "pay", "eco give", "eco take",
            "invsee", "enderchest", "clearinventory", "tphere", "tp", "gamemode", "heal", "feed",
            "exp", "warn", "mute", "unmute", "togglejail", "jail", "kick", "ban", "tempban",
            "kill", "sudo", "sudo chat", "sudo silent", "mail send");
    private static final Pattern SAFE_ENTRY = Pattern.compile("[A-Za-z0-9_.: -]{1,64}");
    private static final String PERMISSION_PREFIX = "essence.";
    /** The player-detail entries the economy page offers, in display order. */
    private static final List<String> ECONOMY_ACTION_IDS = Arrays.asList("eco give", "eco take", "eco set");
    /** The economy page's read-only card, which re-reads the balance when it is clicked. */
    private static final String BALANCE_ENTRY = "balance";
    /** A row of the mail inbox, whose digits are the position {@code /mail clear <n>} takes. */
    private static final String MAIL_MESSAGE_PREFIX = "m";
    /** The mail detail's read-only card, which re-reads the message when it is clicked. */
    private static final String MAIL_CARD = "message";
    /** The characters of a message a list row shows before it is cut short. */
    private static final int MAIL_ROW_CHARS = 32;
    /** The characters of a message one lore line holds. */
    private static final int MAIL_BODY_CHARS = 40;
    /** The row that asks for a new id on a module's list screen; no valid module id starts with a dot. */
    private static final String MODULE_CREATE_ENTRY = ".create";
    /** The row that opens the config.yml key screen of a module that keeps a list screen of its own. */
    private static final String MODULE_SETTINGS_ENTRY = ".settings";
    /** One line row on a hologram's page, followed by its zero-based index. */
    private static final String HOLOGRAM_LINE_PREFIX = "line:";
    /** The actions a hologram's page offers, in display order. */
    private static final List<String> HOLOGRAM_ACTIONS = Arrays.asList("addline", "colour", "permission", "move", "delete");
    /** The settings an NPC's page offers, in display order. */
    private static final List<String> NPC_ACTIONS = Arrays.asList("type", "name", "command", "permission", "cooldown",
            "move", "delete");
    /** One item row on a kit's settings page, followed by its zero-based index. */
    private static final String KIT_ITEM_PREFIX = "item:";
    /** The actions a kit's settings page offers, in display order. */
    private static final List<String> KIT_SETTINGS_ACTIONS = Arrays.asList("additem", "delay", "delete");
    /** The settings a warp's page offers, in display order. */
    private static final List<String> WARP_SETTINGS_ACTIONS = Arrays.asList("category", "permission", "move", "delete");
    private static final String ECONOMY_SCREEN = "economy-detail";
    /** What a player picker hands its choice to: a player's detail page, or their balance page. */
    private static final String PURPOSE_INFO = "info";
    private static final String PURPOSE_ECONOMY = "economy";
    /** Entries of a search result, so a name that is not online reads as one at a glance. */
    private static final String OFFLINE_PREFIX = "offline:";
    private static final String SEARCH_TOKEN = "<name>";
    /** The per-world page's settings, each of which is the key {@code /world settings} takes except the last. */
    private static final List<String> WORLD_SETTING_IDS = Arrays.asList(
            "difficulty", "pvp", "view-distance", "keep-spawn-loaded", "spawn", "gamemode", "gamemode-enforce");
    /** The per-world page's action that asks for the world's name before deleting it. */
    private static final String WORLD_DELETE_ENTRY = "delete";
    /** What the store calls the gamemode a world enforces, which both gamemode entries write through. */
    private static final String WORLD_GAMEMODE = "gamemode";
    /** The enforce switch, which is not a setting of its own: it writes "off", or the mode it turns back on. */
    private static final String WORLD_GAMEMODE_ENFORCE = "gamemode-enforce";
    /** What a world created from the menu is, and everything else it takes: the command's defaults. */
    private static final String WORLD_CREATE_TYPE = "NORMAL";
    /** The node the permissions page is gated on, which is not a command's: the page reads another player's access. */
    private static final String PERMISSIONS_NODE = "essence.gui.permissions";
    /** The player-detail entry that opens the permissions page. */
    private static final String PERMISSIONS_ENTRY = "permissions";
    /** The only entry an offline target's page carries, because an account with no Player holds no permissions. */
    private static final String PERMISSIONS_OFFLINE_ENTRY = "offline";
    /** The prefix whose nodes the page lists, which is what the server reports for Essence's own permissions. */
    private static final String PERMISSIONS_PREFIX = "essence.";
    /** The node editing requires: reading another player's permissions and changing them are different rights. */
    private static final String PERMISSIONS_EDIT_NODE = "essence.gui.permissions.edit";
    /** The value {@code /world settings} takes to stop managing a setting. */
    private static final String UNCHANGED_VALUE = "UNCHANGED";
    /** What a difficulty click cycles through, in the order the server lists them. */
    private static final List<Difficulty> DIFFICULTIES =
            Collections.unmodifiableList(Arrays.asList(Difficulty.values()));
    /** What a view-distance click cycles through, which is every value the store accepts at useful steps. */
    private static final List<Integer> VIEW_DISTANCES =
            Collections.unmodifiableList(Arrays.asList(2, 4, 6, 8, 10, 12, 16, 24, 32));
    /** Footer slot the list page puts its add-entry button in. */
    private static final int SLOT_ADD_ENTRY = 52;
    /** The pending-edit index that means "append a new entry". */
    private static final int ADD_ENTRY = -2;
    private static final long CONFIRM_WINDOW_MS = 5000L;
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
    private static final long INPUT_TIMEOUT_MS = 30000L;

    private final Essence ess;
    private final Map<UUID, MenuHolder> openMenus = new HashMap<>();
    private final Map<UUID, PendingAction> pendingConfirms = new HashMap<>();
    private final ConcurrentHashMap<UUID, PendingInput> pendingInputs = new ConcurrentHashMap<>();
    private final Map<UUID, ConfigDocument> documents = new HashMap<>();
    private final Set<String> definedPermissions = new HashSet<>();
    private final ConfigBrowser configBrowser;
    private PermissionEditor permissionEditor;
    private BukkitTask expiryTask;

    public MenuManager(final Essence ess) {
        this.ess = ess;
        this.permissionEditor = new LuckPermsEditor(ess);
        this.configBrowser = new ConfigBrowser(ess);
        for (final Permission permission : ess.getDescription().getPermissions()) {
            definedPermissions.add(permission.getName().toLowerCase(Locale.ENGLISH));
        }
        startExpiryTask();
    }

    private void startExpiryTask() {
        if (this.expiryTask != null) {
            return;
        }
        this.expiryTask = Bukkit.getScheduler().runTaskTimer(ess, new Runnable() {
            @Override
            public void run() {
                expireInputs();
            }
        }, 20L, 20L);
    }

    /**
     * Starts or stops the repeating input-expiry task with the {@code gui} module toggle.
     *
     * @param active whether the module is enabled
     */
    public void setExpiryTaskActive(final boolean active) {
        if (active) {
            startExpiryTask();
            return;
        }
        if (this.expiryTask != null) {
            this.expiryTask.cancel();
            this.expiryTask = null;
        }
    }

    /**
     * Replaces the write path, which the page has exactly one of: a test drives a fake through it, because a real
     * permissions plugin cannot be hosted by the test server.
     *
     * @param editor the editor the page writes through
     */
    void setPermissionEditor(final PermissionEditor editor) {
        this.permissionEditor = editor;
    }

    public void openMain(final Player player) {
        open(player, MenuHolder.Type.MAIN, 0);
    }

    /**
     * Opens the quests and achievements progress screen for the viewer.
     *
     * @param player who may see the screen
     */
    public void openQuests(final Player player) {
        open(player, MenuHolder.Type.QUESTS, 0, null, null, MenuHolder.Type.MAIN);
    }

    public void open(final Player player, final MenuHolder.Type type, final int page) {
        open(player, type, page, null, null, MenuHolder.Type.MAIN);
    }

    public void open(final Player player, final MenuHolder.Type type, final int page, final String target,
                     final String category, final MenuHolder.Type parent) {
        final User user = ess.getUser(player);
        if (isWorldScreen(type) && (user == null || !user.isAuthorized("essence.world"))) {
            this.refuseWorldBase(player, user);
            return;
        }
        if (!canOpen(user, type)) {
            return;
        }
        final List<String> entries = getEntries(player, type, target, category);
        final int safePage = Math.max(0, Math.min(page, Math.max(0, (entries.size() - 1) / MenuHolder.PAGE_SIZE)));
        final MenuHolder holder = new MenuHolder(type, safePage, entries, title(player, type, safePage, target, category),
                target, category, parent);
        dev.essence.core.metrics.MetricsAccess.increment(this.ess, dev.essence.core.metrics.MetricsCatalog.KEY_GUI_OPENS);
        render(holder, player);
        openMenus.put(player.getUniqueId(), holder);
        player.openInventory(holder.getInventory());
    }

    public void openCategory(final Player player, final String category) {
        if (GuiCommandRegistry.isCategory(category)) {
            open(player, MenuHolder.Type.COMMANDS, 0, null, category, MenuHolder.Type.CATEGORIES);
        } else {
            openMain(player);
        }
    }

    public void openPlayerDetail(final Player player, final String target, final MenuHolder.Type parent) {
        open(player, MenuHolder.Type.PLAYER_DETAIL, 0, target, null, parent);
    }

    /**
     * Opens a player's effective permissions, read-only. A viewer without the node is refused in the words the
     * command layer uses for one, so the two never drift apart.
     *
     * @param player the viewer
     * @param target the player whose permissions are being read
     */
    void openPlayerPermissions(final Player player, final String target) {
        final User user = ess.getUser(player);
        if (user == null || !user.isAuthorized(PERMISSIONS_NODE)) {
            this.refuseLikeCommand(player, user, PERMISSIONS_NODE, "permissions");
            return;
        }
        open(player, MenuHolder.Type.PERMISSIONS, 0, target, null, MenuHolder.Type.PLAYER_DETAIL);
    }

    /** The live player a permissions page reads, or null when that account is not online. */
    private Player permissionsHolder(final String target) {
        return target == null ? null : Bukkit.getPlayerExact(target);
    }

    /**
     * The {@code essence.*} nodes the server reports for a player, which is every node of Essence's own that they
     * hold right now - including the ones a {@code default: op} declaration hands them, because those are held.
     *
     * @param target the player's name
     * @return the node names, sorted, empty when the account is offline or holds none
     */
    /**
     * Whether the server reports the node as held by a player, or null when that account is not loaded to be asked.
     *
     * @param target the player's name
     * @param node the permission node
     * @return the answer, or null when the server has no such player loaded
     */
    private Boolean reportsHeld(final String target, final String node) {
        if (this.permissionsHolder(target) == null) {
            return null;
        }
        return Boolean.valueOf(heldEssenceNodes(target).contains(node));
    }

    private List<String> heldEssenceNodes(final String target) {
        final Player holder = this.permissionsHolder(target);
        if (holder == null) {
            return Collections.emptyList();
        }
        final List<String> nodes = new ArrayList<>();
        for (final PermissionAttachmentInfo info : holder.getEffectivePermissions()) {
            if (info.getValue() && info.getPermission().startsWith(PERMISSIONS_PREFIX)) {
                nodes.add(info.getPermission());
            }
        }
        Collections.sort(nodes, String.CASE_INSENSITIVE_ORDER);
        return nodes;
    }

    /** One node's lore: where the server says the node comes from, and how to take it away when that is allowed. */
    private String permissionLore(final Player player, final String target, final String node) {
        String source = message(player, "permissions-source-default");
        final Player holder = this.permissionsHolder(target);
        if (holder != null) {
            for (final PermissionAttachmentInfo info : holder.getEffectivePermissions()) {
                if (info.getPermission().equals(node) && info.getValue()) {
                    if (info.getAttachment() != null) {
                        source = message(player, "permissions-source-attachment");
                    }
                    break;
                }
            }
        }
        final String hint = colorizeFor(player, message(player, "permissions-hint"))
                .replace("{source}", colorizeFor(player, source));
        if (!this.mayEditPermissions(player) || !this.permissionEditor.isAvailable()) {
            return hint;
        }
        // A row the screen would refuse - a wildcard, one of its own nodes, the viewer's own account - must not
        // invite the click: this is the same answer the click gets, in the same spelling it writes.
        if (target == null || this.permissionEditProblem(player, target, node.trim().toLowerCase(Locale.ENGLISH)) != null) {
            return hint;
        }
        final String revoke = colorizeFor(player, message(player, "permission-revoke-hint"));
        return revoke.isEmpty() ? hint : hint + "\n" + revoke;
    }

    /** Whether the viewer may change a permission, which is a node of its own rather than the reading one. */
    private boolean mayEditPermissions(final Player player) {
        final User user = ess.getUser(player);
        return user != null && user.isAuthorized(PERMISSIONS_EDIT_NODE);
    }

    /**
     * Asks for the node to grant, on the menu's own prompt, and writes it for the page's player. A viewer without the
     * editing node, or a server with no permissions plugin to write through, is told so rather than handed a prompt
     * that could not work.
     *
     * @param player who clicked the button
     * @param target the player whose permissions would change
     */
    void openPermissionGrant(final Player player, final String target) {
        final User user = ess.getUser(player);
        if (user == null || !user.isAuthorized(PERMISSIONS_EDIT_NODE)) {
            this.refuseLikeCommand(player, user, PERMISSIONS_EDIT_NODE, "permissions");
            return;
        }
        if (!this.permissionEditor.isAvailable()) {
            user.sendTl("permissionsNoEditor");
            return;
        }
        final List<String> prompts = Collections.singletonList(SEARCH_TOKEN);
        final boolean useSign = SignInputSupport.isAvailable();
        final String hint = colorizeFor(player, message(player, "permission-grant-command"))
                .replace("{player}", target == null ? "" : target);
        final PendingInput input = new PendingInput(null, target, null, prompts, new ArrayList<String>(),
                System.currentTimeMillis() + INPUT_TIMEOUT_MS, useSign, signLocation(player, 0), hint,
                new PromptAnswer() {
                    @Override
                    public void accept(final Player granter, final List<String> answers) {
                        runPermissionWrite(granter, target, answers.get(0), true);
                    }
                });
        pendingInputs.put(player.getUniqueId(), input);
        prompt(player, input, prompts.get(0));
    }

    /** One click on a listed node: with the editing node held, a right click takes that node away. */
    private void permissionClick(final Player player, final MenuHolder holder, final String entry, final ClickType click) {
        if (PERMISSIONS_OFFLINE_ENTRY.equals(entry) || click != ClickType.RIGHT) {
            return;
        }
        this.runPermissionWrite(player, holder.getTarget(), entry, false);
    }

    /**
     * Writes one node for one player through the permissions plugin, then draws the page from what the server reports
     * afterwards rather than from what was asked for.
     *
     * @param player who asked
     * @param target the player whose permissions change
     * @param node the node, as typed or as listed
     * @param value true to grant it, false to revoke it
     */
    void runPermissionWrite(final Player player, final String target, final String node, final boolean value) {
        final User user = ess.getUser(player);
        if (user == null || !user.isAuthorized(PERMISSIONS_EDIT_NODE)) {
            this.refuseLikeCommand(player, user, PERMISSIONS_EDIT_NODE, "permissions");
            return;
        }
        if (!this.permissionEditor.isAvailable()) {
            user.sendTl("permissionsNoEditor");
            return;
        }
        if (target == null) {
            return;
        }
        final String trimmed = node == null ? "" : node.trim().toLowerCase(Locale.ENGLISH);
        final String problem = this.permissionEditProblem(player, target, trimmed);
        if (problem != null) {
            user.sendTl(problem, trimmed);
            return;
        }
        this.permissionEditor.setPermission(target, trimmed, value, new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                final Boolean heldNow = reportsHeld(target, trimmed);
                if (heldNow == null) {
                    // The write went through, but only a player the server has loaded can be asked what it holds.
                    user.sendTl("permissionsEditUnreported", trimmed, target);
                } else {
                    user.sendTl(heldNow.booleanValue() ? "permissionsEditHeld" : "permissionsEditAbsent",
                            trimmed, target);
                }
                open(player, MenuHolder.Type.PERMISSIONS, 0, target, null, MenuHolder.Type.PLAYER_DETAIL);
            }
        });
    }

    /**
     * Why a node cannot be written from the page, or null when it can. This is not a second permission system: the
     * answer is the plugin.yml declaration, so the screen cannot invent a node the command layer never asked for, and
     * a wildcard - its own included - is never written.
     *
     * @param viewer who is editing
     * @param target the player being edited
     * @param node the node as typed, already trimmed and lowercased
     * @return the message key of the refusal, or null
     */
    private String permissionEditProblem(final Player viewer, final String target, final String node) {
        if (node.isEmpty()) {
            return "permissionsNodeEmpty";
        }
        if (node.indexOf('*') >= 0) {
            return "permissionsNodeWildcard";
        }
        if (!this.definedPermissions.contains(node)) {
            return "permissionsNodeUndeclared";
        }
        if (PERMISSIONS_NODE.equals(node) || PERMISSIONS_EDIT_NODE.equals(node)) {
            return "permissionsNodeReserved";
        }
        if (target.equalsIgnoreCase(viewer.getName())) {
            return "permissionsSelfEdit";
        }
        return null;
    }

    /** Closes every menu and discards pending GUI state (used on reload/disable). */
    public void closeAll() {
        SignInputSupport.restoreAll();
        for (final MenuHolder holder : openMenus.values()) {
            final Inventory inventory = holder.getInventory();
            for (final HumanEntity viewer : new ArrayList<>(inventory.getViewers())) {
                viewer.closeInventory();
            }
            inventory.clear();
        }
        openMenus.clear();
        pendingConfirms.clear();
        pendingInputs.clear();
        documents.clear();
    }

    public void reload() {
        closeAll();
    }

    public void onQuit(final Player player) {
        final UUID uuid = player.getUniqueId();
        SignInputSupport.onQuit(player);
        openMenus.remove(uuid);
        pendingConfirms.remove(uuid);
        pendingInputs.remove(uuid);
        documents.remove(uuid);
    }

    public void handleClick(final Player player, final MenuHolder holder, final int slot, final ClickType click) {
        if (slot == MenuHolder.SLOT_BACK) {
            goBack(player, holder);
            return;
        }
        if (slot == MenuHolder.SLOT_CLOSE) {
            player.closeInventory();
            return;
        }
        final boolean hasPrevious = holder.getPage() > 0;
        final boolean hasNext = (holder.getPage() + 1) * MenuHolder.PAGE_SIZE < holder.getEntries().size();
        if (slot == MenuHolder.SLOT_PREVIOUS && hasPrevious) {
            open(player, holder.getType(), holder.getPage() - 1, holder.getTarget(), holder.getCategory(), holder.getParent());
            return;
        }
        if (slot == MenuHolder.SLOT_NEXT && hasNext) {
            open(player, holder.getType(), holder.getPage() + 1, holder.getTarget(), holder.getCategory(), holder.getParent());
            return;
        }
        if (holder.getType() == MenuHolder.Type.COMMANDS && GuiCommandRegistry.MODERATION.equals(holder.getCategory())) {
            final User tabUser = ess.getUser(player);
            if (slot == MenuHolder.SLOT_ACTION && tabUser != null && tabUser.isAuthorized("essence.jails")) {
                open(player, MenuHolder.Type.JAILS, 0, null, GuiCommandRegistry.MODERATION, MenuHolder.Type.COMMANDS);
                return;
            }
            if (slot == MenuHolder.SLOT_ACTION_2 && tabUser != null && tabUser.isAuthorized("essence.jailedplayers")) {
                open(player, MenuHolder.Type.JAILED_PLAYERS, 0, null, GuiCommandRegistry.MODERATION, MenuHolder.Type.COMMANDS);
                return;
            }
            if (slot == MenuHolder.SLOT_ACTION_3 && tabUser != null && tabUser.isAuthorized("essence.warn")) {
                open(player, MenuHolder.Type.WARNINGS, 0, null, GuiCommandRegistry.MODERATION, MenuHolder.Type.COMMANDS);
                return;
            }
            if (slot == MenuHolder.SLOT_ACTION_5 && tabUser != null && tabUser.isAuthorized("essence.ban")) {
                open(player, MenuHolder.Type.BANS, 0, null, GuiCommandRegistry.MODERATION, MenuHolder.Type.COMMANDS);
                return;
            }
            if (slot == MenuHolder.SLOT_ACTION_4 && tabUser != null && tabUser.isAuthorized("essence.mute")) {
                open(player, MenuHolder.Type.MUTES, 0, null, GuiCommandRegistry.MODERATION, MenuHolder.Type.COMMANDS);
                return;
            }
        }
        if (slot == MenuHolder.SLOT_ACTION && holder.getType() == MenuHolder.Type.TELEPORT) {
            // The row is drawn only for a holder of essence.tpaccept, so this slot is empty for everyone else and
            // pressing it must not answer for a row that was never on their screen.
            final User requestsUser = ess.getUser(player);
            if (requestsUser != null && requestsUser.isAuthorized("essence.tpaccept")) {
                open(player, MenuHolder.Type.REQUESTS, 0, null, null, MenuHolder.Type.TELEPORT);
            }
            return;
        }
        if (slot == MenuHolder.SLOT_ACTION && holder.getType() == MenuHolder.Type.KITS) {
            final GuiCommand create = GuiCommandRegistry.get("kit-screen:create");
            if (create != null) {
                startCommand(player, create, null, click);
            }
            return;
        }
        if (slot == MenuHolder.SLOT_ACTION && holder.getType() == MenuHolder.Type.PLAYERS) {
            if (PURPOSE_ECONOMY.equals(holder.getCategory())) {
                openCategory(player, GuiCommandRegistry.ECONOMY);
            } else {
                openSearch(player, holder.getCategory(), holder.getParent());
            }
            return;
        }
        if (slot == MenuHolder.SLOT_ACTION && holder.getType() == MenuHolder.Type.SEARCH) {
            openSearch(player, holder.getCategory(), holder.getParent());
            return;
        }
        if (slot == MenuHolder.SLOT_ACTION && holder.getType() == MenuHolder.Type.WORLDS) {
            this.openWorldCreate(player);
            return;
        }
        if (slot == MenuHolder.SLOT_ACTION && holder.getType() == MenuHolder.Type.PERMISSIONS) {
            this.openPermissionGrant(player, holder.getTarget());
            return;
        }
        if (holder.getType() == MenuHolder.Type.CONFIG_LIST && slot == SLOT_ADD_ENTRY) {
            this.promptValue(player, holder.getTarget(), holder.getCategory(), ADD_ENTRY);
            return;
        }
        if (slot < 0 || slot >= MenuHolder.PAGE_SIZE) {
            return;
        }
        final int index = holder.getPage() * MenuHolder.PAGE_SIZE + slot;
        if (index >= holder.getEntries().size()) {
            return;
        }
        final String entry = holder.getEntries().get(index);
        if (holder.getType() == MenuHolder.Type.CONFIG_FILES) {
            // A warp file is named by its folder, so its id carries a slash the command guard would refuse.
            if (click == ClickType.RIGHT) {
                this.openConfigLive(player, entry);
            } else {
                this.openConfigDocument(player, entry);
            }
            return;
        }
        if (!SAFE_ENTRY.matcher(entry).matches()) {
            player.sendMessage(colorizeFor(player, message(player, "invalid-entry")));
            return;
        }
        switch (holder.getType()) {
            case MAIN:
                openFromMain(player, entry);
                break;
            case CATEGORIES:
                openCategory(player, entry);
                break;
            case COMMANDS: {
                final GuiCommand command = GuiCommandRegistry.get(entry);
                if (command != null) {
                    startCommand(player, command, null, click);
                }
                break;
            }
            case SEARCH:
                openChosenPlayer(player, entryName(entry), holder.getCategory(), holder.getParent());
                break;
            case PLAYERS:
                openChosenPlayer(player, entry, holder.getCategory(), holder.getParent());
                break;
            case PLAYER_DETAIL: {
                if (PERMISSIONS_ENTRY.equals(entry)) {
                    this.openPlayerPermissions(player, holder.getTarget());
                    break;
                }
                final GuiCommand action = GuiCommandRegistry.get("player:" + entry);
                if (action != null) {
                    startCommand(player, action, holder.getTarget(), click);
                }
                break;
            }
            case PERMISSIONS:
                this.permissionClick(player, holder, entry, click);
                break;
            case WARNINGS:
                if (click == ClickType.RIGHT) {
                    openPlayerDetail(player, entry, MenuHolder.Type.WARNINGS);
                } else {
                    open(player, MenuHolder.Type.WARNINGS_DETAIL, 0, entry, holder.getCategory(), MenuHolder.Type.WARNINGS);
                }
                break;
            case WARNINGS_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("warnings-detail:" + entry);
                if (action != null) {
                    startCommand(player, action, holder.getTarget(), click);
                } else if (!entry.startsWith("w")) {
                    player.sendMessage(colorizeFor(player, message(player, "invalid-entry")));
                }
                break;
            }
            case BANS: {
                if (click == ClickType.RIGHT) {
                    openPlayerDetail(player, entry, MenuHolder.Type.BANS);
                } else {
                    final User user = ess.getUser(player);
                    if (user != null && !user.isAuthorized("essence.unban")) {
                        user.sendTl("noPerm", "essence.unban");
                        break;
                    }
                    player.performCommand("unban " + entry);
                    player.closeInventory();
                }
                break;
            }
            case MAIL: {
                if (entry.startsWith(MAIL_MESSAGE_PREFIX)) {
                    open(player, MenuHolder.Type.MAIL_DETAIL, 0, entry, null, MenuHolder.Type.MAIL);
                }
                break;
            }
            case MAIL_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("mail-detail:" + entry);
                if (action != null) {
                    // /mail clear takes the position as a number, so the row hands over the digits its page
                    // was opened on rather than the inbox row's own name.
                    startCommand(player, action, null, mailPosition(holder.getTarget()), click);
                }
                break;
            }
            case MUTES: {
                if (click == ClickType.RIGHT) {
                    openPlayerDetail(player, entry, MenuHolder.Type.MUTES);
                } else {
                    final User user = ess.getUser(player);
                    if (user != null && !user.isAuthorized("essence.mute")) {
                        user.sendTl("noPerm", "essence.mute");
                        break;
                    }
                    player.performCommand("mute " + entry);
                    player.closeInventory();
                }
                break;
            }
            case HOMES: {
                if (click == ClickType.RIGHT) {
                    open(player, MenuHolder.Type.HOME_DETAIL, 0, entry, null, MenuHolder.Type.HOMES);
                    break;
                }
                final User user = ess.getUser(player);
                final String refusal = user == null ? null : homeRefusalNode(user, entry);
                if (refusal == null) {
                    player.performCommand("home " + entry);
                    player.closeInventory();
                } else {
                    ess.showError(user.getSource(), new TranslatableException("noPerm", refusal), "home");
                }
                break;
            }
            case HOME_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("home-detail:" + entry);
                if (action != null) {
                    startCommand(player, action, holder.getTarget(), click);
                }
                break;
            }
            case WARPS:
                if (click == ClickType.RIGHT) {
                    open(player, MenuHolder.Type.WARP_DETAIL, 0, entry, null, MenuHolder.Type.WARPS);
                } else if (warpAllowed(player, entry)) {
                    player.performCommand("warp " + entry);
                    player.closeInventory();
                }
                break;
            case WARP_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("warp-detail:" + entry);
                if (action != null && (!"teleport".equals(action.getId()) || warpAllowed(player, holder.getTarget()))) {
                    startCommand(player, action, holder.getTarget(), click);
                }
                break;
            }
            case KITS:
                if (click == ClickType.RIGHT) {
                    open(player, MenuHolder.Type.KIT_DETAIL, 0, entry, null, MenuHolder.Type.KITS);
                } else if (kitAllowed(player, entry)) {
                    player.performCommand("kit " + entry);
                    player.closeInventory();
                }
                break;
            case KIT_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("kit-detail:" + entry);
                if (action != null && (!kitNeedsNode(action.getId()) || kitAllowed(player, holder.getTarget()))) {
                    startCommand(player, action, holder.getTarget(), click);
                }
                break;
            }
            case TELEPORT:
                player.performCommand(click == ClickType.RIGHT ? "tp " + entry : "tpa " + entry);
                player.closeInventory();
                break;
            case EXP: {
                final GuiCommand action = GuiCommandRegistry.get("exp:" + entry);
                if (action != null) {
                    final User user = ess.getUser(player);
                    final String node = expNode(action.getId());
                    if (user != null && !user.isAuthorized(node)) {
                        user.sendTl("noAccessSubCommand", "/exp " + action.getId());
                        break;
                    }
                    startCommand(player, action, holder.getTarget(), click);
                }
                break;
            }
            case REQUESTS: {
                final String action = requestAction(entry, click);
                final String target = requestName(entry);
                if (action != null && target != null) {
                    final String node = "essence." + action;
                    final User user = ess.getUser(player);
                    if (user != null && !user.isAuthorized(node)) {
                        user.sendTl("noPerm", node);
                        break;
                    }
                    player.performCommand(action + " " + target);
                    player.closeInventory();
                }
                break;
            }
            case ECONOMY_PLAYER: {
                if (BALANCE_ENTRY.equals(entry)) {
                    open(player, MenuHolder.Type.ECONOMY_PLAYER, 0, holder.getTarget(), null, holder.getParent());
                } else {
                    final GuiCommand action = GuiCommandRegistry.get(ECONOMY_SCREEN + ":" + entry);
                    if (action != null) {
                        startCommand(player, action, holder.getTarget(), click);
                    }
                }
                break;
            }
            case WORLDS: {
                final User worldUser = ess.getUser(player);
                if (worldUser == null || !worldUser.isAuthorized("essence.world.settings")) {
                    this.refuseLikeCommand(player, worldUser, "essence.world.settings", "world");
                    break;
                }
                open(player, MenuHolder.Type.WORLD_DETAIL, 0, entry, null, MenuHolder.Type.WORLDS);
                break;
            }
            case WORLD_DETAIL:
                this.worldSettingClick(player, holder, entry, click);
                break;
            case MODERATION:
                openCategory(player, GuiCommandRegistry.MODERATION);
                break;
            case CONFIG:
                if (click == ClickType.RIGHT) {
                    this.openConfigFiles(player);
                } else {
                    this.reloadFromMenu(player, entry);
                }
                break;
            case CONFIG_KEYS: {
                final ConfigDocument document = this.documents.get(player.getUniqueId());
                if (document != null && document.isList(entry)) {
                    this.open(player, MenuHolder.Type.CONFIG_LIST, 0, document.id(), entry, MenuHolder.Type.CONFIG_KEYS);
                } else {
                    this.promptValue(player, holder.getTarget(), entry, -1);
                }
                break;
            }
            case CONFIG_LIVE:
                break;
            case QUESTS:
                open(player, MenuHolder.Type.QUESTS, 0, null, null, MenuHolder.Type.MAIN);
                break;
            case MODULES:
                if (click == ClickType.RIGHT) {
                    this.openModuleSettings(player, entry);
                } else {
                    this.toggleModule(player, entry);
                }
                break;
            case MODULE_SETTINGS:
                this.editModuleSetting(player, holder.getTarget(), entry);
                break;
            case REWARDS:
                this.editRewardSetting(player, entry);
                break;
            case REPORTS:
                this.reportsClick(player, holder, entry);
                break;
            case TICKETS:
                this.openTicketDetail(player, holder, entry);
                break;
            case TICKET_DETAIL:
                this.ticketDetailClick(player, holder, entry);
                break;
            case HOLOGRAMS:
                this.hologramsClick(player, entry);
                break;
            case HOLOGRAM_DETAIL:
                this.hologramDetailClick(player, holder, entry, click);
                break;
            case NPCS:
                this.npcsClick(player, entry);
                break;
            case NPC_DETAIL:
                this.npcDetailClick(player, holder, entry, click);
                break;
            case KIT_SETTINGS:
                this.kitSettingsClick(player, entry);
                break;
            case KIT_SETTINGS_DETAIL:
                this.kitDetailClick(player, holder, entry, click);
                break;
            case WARP_SETTINGS:
                this.warpSettingsClick(player, entry);
                break;
            case WARP_SETTINGS_DETAIL:
                this.warpDetailClick(player, holder, entry, click);
                break;
            case CONFIG_LIST:
                if (click == ClickType.RIGHT) {
                    this.removeEntry(player, holder, index);
                } else {
                    this.promptValue(player, holder.getTarget(), holder.getCategory(), index);
                }
                break;
            case SETTINGS: {
                final GuiCommand action = GuiCommandRegistry.get("settings:" + entry);
                if (action != null) {
                    startCommand(player, action, holder.getTarget(), click);
                }
                break;
            }
            case JAILS:
                open(player, MenuHolder.Type.JAIL_DETAIL, 0, entry, holder.getCategory(), MenuHolder.Type.JAILS);
                break;
            case JAIL_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("jail-detail:" + entry);
                if (action != null) {
                    startCommand(player, action, holder.getTarget(), click);
                }
                break;
            }
            case JAILED_PLAYERS:
                if (click == ClickType.RIGHT) {
                    openPlayerDetail(player, entry, MenuHolder.Type.JAILED_PLAYERS);
                } else {
                    final User user = ess.getUser(player);
                    if (user != null && !user.isAuthorized("essence.togglejail")) {
                        user.sendTl("noPerm", "essence.togglejail");
                        break;
                    }
                    player.performCommand("togglejail " + entry);
                    player.closeInventory();
                }
                break;
            default:
                break;
        }
    }

    /**
     * Reloads one file, or every file, from the configs page.
     *
     * <p>The reload parses and validates on this thread and swaps on the next tick, so the click returns at once and
     * the report arrives when the swap has run. The page is reopened so the admin can reload the next file without
     * walking back into the menus.</p>
     */
    private void reloadFromMenu(final Player player, final String entry) {
        final User reloadUser = ess.getUser(player);
        if (reloadUser == null || !reloadUser.isAuthorized("essence.reload")) {
            this.refuseLikeCommand(player, reloadUser, "essence.reload", "essence");
            return;
        }
        final ConfigReloadService service = ess.getConfigReload();
        final List<String> ids = "all".equalsIgnoreCase(entry) ? service.ids() : Collections.singletonList(entry);
        service.reload(ids, results -> {
            ReloadReport.send(new CommandSource(ess, player), results, service.ids());
            this.open(player, MenuHolder.Type.CONFIG, 0);
        });
    }

    /** Opens the list of files the menus can edit, from a right-click on the configs page. */
    private void openConfigFiles(final Player player) {
        this.open(player, MenuHolder.Type.CONFIG_FILES, 0, null, null, MenuHolder.Type.CONFIG);
    }

    /**
     * Opens one file as a draft and shows its keys. The draft lives for as long as the page does, so a value typed into
     * the prompt lands in the same draft the page was drawn from.
     */
    private void openConfigDocument(final Player player, final String documentId) {
        if (!this.mayEdit(player, documentId)) {
            return;
        }
        final ConfigDocument document;
        try {
            document = ess.getConfigEditor().open(documentId);
        } catch (final ConfigCandidateException refused) {
            final CommandSource source = new CommandSource(ess, player);
            for (final ConfigProblem problem : refused.problems()) {
                source.sendTl("reloadFileRefused", documentId, problem.describe());
            }
            return;
        }
        this.documents.put(player.getUniqueId(), document);
        this.open(player, MenuHolder.Type.CONFIG_KEYS, 0, document.id(), null, MenuHolder.Type.CONFIG_FILES);
    }

    /**
     * Flips one module's {@code modules.<id>.enabled} switch through the config editor.
     *
     * <p>The write goes through the same draft, validation, backup and reload path the configs page uses, so a value
     * the store refuses leaves the file as it was and the refusal reaches the admin. The module screen is drawn
     * again once the reload has swapped, so the state it shows is the state the plugin is running on.</p>
     *
     * @param player who clicked
     * @param moduleId the module id under {@code modules:}
     */
    private void toggleModule(final Player player, final String moduleId) {
        if (!this.mayEdit(player, "config.yml")) {
            return;
        }
        final boolean enabled = ess.getModules().isEnabled(moduleId);
        final ConfigDocument document;
        try {
            document = ess.getConfigEditor().open("config.yml");
        } catch (final ConfigCandidateException refused) {
            final CommandSource source = new CommandSource(ess, player);
            for (final ConfigProblem problem : refused.problems()) {
                source.sendTl("reloadFileRefused", "config.yml", problem.describe());
            }
            return;
        }
        document.setValue("modules." + moduleId + ".enabled", String.valueOf(!enabled));
        final ConfigReloadService reload = ess.getConfigReload();
        final List<ConfigProblem> refused = document.save(reload, new CommandSource(ess, player), reload.ids());
        if (!refused.isEmpty()) {
            for (final ConfigProblem problem : refused) {
                this.refuse(player, this.message(player, "config-refused").replace("{reason}", problem.describe()));
            }
            return;
        }
        final User user = ess.getUser(player);
        if (user != null) {
            user.sendTl(enabled ? "moduleDisabled" : "moduleEnabled", moduleId);
        }
        Bukkit.getScheduler().runTaskLater(ess, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    open(player, MenuHolder.Type.MODULES, 0, null, null, MenuHolder.Type.MAIN);
                }
            }
        }, 3L);
    }

    /** Opens the settings screen a module owns, when it has one. */
    private void openModuleSettings(final Player player, final String moduleId) {
        if ("holograms".equals(moduleId)) {
            this.open(player, MenuHolder.Type.HOLOGRAMS, 0, null, null, MenuHolder.Type.MODULES);
        } else if ("npcs".equals(moduleId)) {
            this.open(player, MenuHolder.Type.NPCS, 0, null, null, MenuHolder.Type.MODULES);
        } else if ("kits".equals(moduleId)) {
            this.open(player, MenuHolder.Type.KIT_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
        } else if ("warps".equals(moduleId)) {
            this.open(player, MenuHolder.Type.WARP_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
        } else if (ModuleSettings.file(moduleId) != null) {
            this.openModuleSettingKeys(player, moduleId);
        }
    }

    /** Opens the config-key screen of one module, refusing a viewer who cannot edit that key's file. */
    private void openModuleSettingKeys(final Player player, final String moduleId) {
        final String file = ModuleSettings.file(moduleId);
        if (file == null || !this.mayEdit(player, file)) {
            return;
        }
        this.open(player, MenuHolder.Type.MODULE_SETTINGS, 0, moduleId, null, MenuHolder.Type.MODULES);
    }

    /** One click on a module setting: asks for the new value and writes it through the config editor. */
    private void editModuleSetting(final Player player, final String moduleId, final String key) {
        final String file = ModuleSettings.file(moduleId);
        if (file == null || !this.mayEdit(player, file)) {
            return;
        }
        final String type = this.configBrowser.type(file, key);
        if ("LIST".equals(type) || "SECTION".equals(type) || !ess.getConfigReload().ids().contains(file)
                || !ess.getConfigEditor().knows(file)) {
            this.sayGui(player, "module-setting-read-only-click", "path", key);
            return;
        }
        this.promptModule(player, "module-setting-prompt", Collections.singletonList("<value>"),
                (editor, answers) -> this.writeModuleSetting(editor, moduleId, file, key, answers.get(0)));
    }

    /**
     * Writes one answered setting through the config editor, so a refused value leaves the file as it was and the
     * store's reason reaches the admin; the screen is drawn again once the reload has swapped.
     */
    private void writeModuleSetting(final Player player, final String moduleId, final String file,
                                    final String key, final String text) {
        final String refusal = ModuleSettings.refusal(moduleId, key, text);
        if (refusal != null) {
            this.sayGui(player, refusal, "value", text == null ? "" : text.trim());
            this.openModuleSettingKeys(player, moduleId);
            return;
        }
        final ConfigDocument document;
        try {
            document = ess.getConfigEditor().open(file);
        } catch (final ConfigCandidateException refused) {
            final CommandSource source = new CommandSource(ess, player);
            for (final ConfigProblem problem : refused.problems()) {
                source.sendTl("reloadFileRefused", file, problem.describe());
            }
            return;
        }
        document.setValue(ModuleSettings.configKey(key), ModuleSettings.storedValue(key, text));
        final ConfigReloadService reload = ess.getConfigReload();
        final List<ConfigProblem> refused = document.save(reload, new CommandSource(ess, player), reload.ids());
        if (!refused.isEmpty()) {
            for (final ConfigProblem problem : refused) {
                this.refuse(player, this.message(player, "config-refused").replace("{reason}", problem.describe()));
            }
            return;
        }
        final User user = ess.getUser(player);
        if (user != null) {
            user.sendTl("configEditWritten", file);
        }
        Bukkit.getScheduler().runTaskLater(ess, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    openModuleSettingKeys(player, moduleId);
                }
            }
        }, 3L);
    }

    /** One click on the hologram list: the create row asks for an id and a line, an id opens its page. */
    private void hologramsClick(final Player player, final String entry) {
        if (MODULE_CREATE_ENTRY.equals(entry)) {
            this.promptModule(player, "hologram-create-prompt", Arrays.asList("<id>", "<text>"),
                    (creator, answers) -> createHologram(creator, answers.get(0), answers.get(1)));
            return;
        }
        if (MODULE_SETTINGS_ENTRY.equals(entry)) {
            this.openModuleSettingKeys(player, "holograms");
            return;
        }
        this.open(player, MenuHolder.Type.HOLOGRAM_DETAIL, 0, entry, null, MenuHolder.Type.HOLOGRAMS);
    }

    /** One click on a hologram page: its lines, and the actions that edit the definition. */
    private void hologramDetailClick(final Player player, final MenuHolder holder, final String entry,
                                     final ClickType click) {
        final Holograms holograms = ess.getHolograms();
        final String id = holder.getTarget();
        final Hologram hologram = id == null ? null : holograms.get(id);
        if (hologram == null) {
            this.open(player, MenuHolder.Type.HOLOGRAMS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (entry.startsWith(HOLOGRAM_LINE_PREFIX)) {
            final int index = this.lineIndex(entry);
            if (index < 0 || index >= hologram.getLines().size()) {
                return;
            }
            if (click == ClickType.RIGHT) {
                if (hologram.getLines().size() <= 1) {
                    this.tell(player, "hologramLastLine", id);
                    return;
                }
                if (this.moduleWrite(player, () -> holograms.removeLine(id, index))) {
                    this.tell(player, "hologramLineRemoved", id, index + 1);
                }
                this.open(player, MenuHolder.Type.HOLOGRAM_DETAIL, 0, id, null, MenuHolder.Type.HOLOGRAMS);
                return;
            }
            this.promptModule(player, "hologram-line-prompt", Collections.singletonList("<text>"),
                    (editor, answers) -> editHologramLine(editor, id, index, answers.get(0)));
            return;
        }
        if ("addline".equals(entry)) {
            if (hologram.getLines().size() >= holograms.maxLines()) {
                this.tell(player, "hologramTooManyLines", holograms.maxLines());
                return;
            }
            this.promptModule(player, "hologram-addline-prompt", Collections.singletonList("<text>"),
                    (editor, answers) -> addHologramLine(editor, id, answers.get(0)));
            return;
        }
        if ("colour".equals(entry)) {
            if (this.moduleWrite(player, () -> holograms.recolour(id))) {
                this.sayGui(player, "hologram-colour-set", "id", id);
            }
            this.open(player, MenuHolder.Type.HOLOGRAM_DETAIL, 0, id, null, MenuHolder.Type.HOLOGRAMS);
            return;
        }
        if ("permission".equals(entry)) {
            this.promptModule(player, "hologram-permission-prompt", Collections.singletonList("<node>"),
                    (editor, answers) -> setHologramPermission(editor, id, answers.get(0)));
            return;
        }
        if ("move".equals(entry)) {
            if (this.moduleWrite(player, () -> holograms.move(id, player.getLocation()))) {
                this.tell(player, "hologramMoved", id);
            }
            this.open(player, MenuHolder.Type.HOLOGRAM_DETAIL, 0, id, null, MenuHolder.Type.HOLOGRAMS);
            return;
        }
        if ("delete".equals(entry)) {
            this.promptModule(player, "module-delete-prompt", Collections.singletonList("<id>"),
                    (deleter, answers) -> deleteHologram(deleter, id, answers.get(0)));
        }
    }

    /** Creates a hologram from the two answers, refusing an id, duplicate or empty line in words that name it. */
    void createHologram(final Player player, final String rawId, final String rawLine) {
        final Holograms holograms = ess.getHolograms();
        final String id = rawId == null ? "" : rawId.trim().toLowerCase(Locale.ENGLISH);
        if (!Holograms.isValidId(id)) {
            this.tell(player, "hologramBadId", rawId == null ? "" : rawId);
            this.open(player, MenuHolder.Type.HOLOGRAMS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (holograms.exists(id)) {
            this.tell(player, "hologramExists", id);
            this.open(player, MenuHolder.Type.HOLOGRAMS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        final String line = rawLine == null ? "" : rawLine.trim();
        if (line.isEmpty()) {
            this.sayGui(player, "module-value-empty", "value", "line");
            this.open(player, MenuHolder.Type.HOLOGRAMS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (this.moduleWrite(player, () -> holograms.create(id, player.getLocation(), line, ""))) {
            this.tell(player, "hologramCreated", id);
        }
        this.open(player, MenuHolder.Type.HOLOGRAMS, 0, null, null, MenuHolder.Type.MODULES);
    }

    /** Replaces one line from the prompt, then redraws the hologram's page. */
    void editHologramLine(final Player player, final String id, final int index, final String rawText) {
        final String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            this.sayGui(player, "module-value-empty", "value", "line");
        } else if (this.moduleWrite(player, () -> ess.getHolograms().setLine(id, index, text))) {
            this.tell(player, "hologramLineSet", id, index + 1);
        }
        this.open(player, MenuHolder.Type.HOLOGRAM_DETAIL, 0, id, null, MenuHolder.Type.HOLOGRAMS);
    }

    /** Appends one line from the prompt, then redraws the hologram's page. */
    void addHologramLine(final Player player, final String id, final String rawText) {
        final String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            this.sayGui(player, "module-value-empty", "value", "line");
        } else if (this.moduleWrite(player, () -> ess.getHolograms().addLine(id, text))) {
            this.tell(player, "hologramLineAdded", id);
        }
        this.open(player, MenuHolder.Type.HOLOGRAM_DETAIL, 0, id, null, MenuHolder.Type.HOLOGRAMS);
    }

    /** Sets or clears a hologram's permission from the prompt, then redraws its page. */
    void setHologramPermission(final Player player, final String id, final String rawNode) {
        final Holograms holograms = ess.getHolograms();
        if (holograms.get(id) == null) {
            this.open(player, MenuHolder.Type.HOLOGRAMS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        final String node = rawNode == null ? "" : rawNode.trim();
        final boolean clearing = node.isEmpty() || "none".equalsIgnoreCase(node) || "-".equals(node);
        if (this.moduleWrite(player, () -> holograms.setPermission(id, clearing ? "" : node))) {
            if (clearing) {
                this.tell(player, "hologramPermissionCleared", id);
            } else {
                this.tell(player, "hologramPermissionSet", id, node);
            }
        }
        this.open(player, MenuHolder.Type.HOLOGRAM_DETAIL, 0, id, null, MenuHolder.Type.HOLOGRAMS);
    }

    /** Deletes a hologram once the id has been typed back, then returns to the list. */
    void deleteHologram(final Player player, final String id, final String typed) {
        final String answer = typed == null ? "" : typed.trim();
        if (!id.equals(answer)) {
            this.sayGui(player, "module-delete-mismatch", "id", id);
            this.open(player, MenuHolder.Type.HOLOGRAM_DETAIL, 0, id, null, MenuHolder.Type.HOLOGRAMS);
            return;
        }
        if (this.moduleWrite(player, () -> ess.getHolograms().delete(id))) {
            this.tell(player, "hologramDeleted", id);
        }
        this.open(player, MenuHolder.Type.HOLOGRAMS, 0, null, null, MenuHolder.Type.MODULES);
    }

    /** One click on the NPC list: the create row asks for an id and a name, an id opens its page. */
    private void npcsClick(final Player player, final String entry) {
        if (MODULE_CREATE_ENTRY.equals(entry)) {
            this.promptModule(player, "npc-create-prompt", Arrays.asList("<id>", "<name>"),
                    (creator, answers) -> createNpc(creator, answers.get(0), answers.get(1)));
            return;
        }
        if (MODULE_SETTINGS_ENTRY.equals(entry)) {
            this.openModuleSettingKeys(player, "npcs");
            return;
        }
        this.open(player, MenuHolder.Type.NPC_DETAIL, 0, entry, null, MenuHolder.Type.NPCS);
    }

    /** One click on an NPC page: each row asks for its field, or moves or deletes the NPC. */
    private void npcDetailClick(final Player player, final MenuHolder holder, final String entry,
                                final ClickType click) {
        final Npcs npcs = ess.getNpcs();
        final String id = holder.getTarget();
        if (id == null || npcs.get(id) == null) {
            this.open(player, MenuHolder.Type.NPCS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if ("type".equals(entry)) {
            this.promptModule(player, "npc-type-prompt", Collections.singletonList("<type>"),
                    (editor, answers) -> setNpcType(editor, id, answers.get(0)));
        } else if ("name".equals(entry)) {
            this.promptModule(player, "npc-name-prompt", Collections.singletonList("<name>"),
                    (editor, answers) -> setNpcName(editor, id, answers.get(0)));
        } else if ("command".equals(entry)) {
            this.promptModule(player, "npc-command-prompt", Collections.singletonList("<command>"),
                    (editor, answers) -> setNpcCommand(editor, id, answers.get(0)));
        } else if ("permission".equals(entry)) {
            this.promptModule(player, "npc-permission-prompt", Collections.singletonList("<node>"),
                    (editor, answers) -> setNpcPermission(editor, id, answers.get(0)));
        } else if ("cooldown".equals(entry)) {
            this.promptModule(player, "npc-cooldown-prompt", Collections.singletonList("<millis>"),
                    (editor, answers) -> setNpcCooldown(editor, id, answers.get(0)));
        } else if ("move".equals(entry)) {
            if (this.moduleWrite(player, () -> npcs.move(id, player.getLocation()))) {
                this.tell(player, "npcMoved", id);
            }
            this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
        } else if ("delete".equals(entry)) {
            this.promptModule(player, "module-delete-prompt", Collections.singletonList("<id>"),
                    (deleter, answers) -> deleteNpc(deleter, id, answers.get(0)));
        }
    }

    /** Creates an NPC from the two answers, refusing an id, duplicate or empty name in words that name it. */
    void createNpc(final Player player, final String rawId, final String rawName) {
        final Npcs npcs = ess.getNpcs();
        final String id = rawId == null ? "" : rawId.trim().toLowerCase(Locale.ENGLISH);
        if (!Npcs.isValidId(id)) {
            this.tell(player, "npcBadId", rawId == null ? "" : rawId);
            this.open(player, MenuHolder.Type.NPCS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (npcs.exists(id)) {
            this.tell(player, "npcExists", id);
            this.open(player, MenuHolder.Type.NPCS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        final String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            this.sayGui(player, "module-value-empty", "value", "name");
            this.open(player, MenuHolder.Type.NPCS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (this.moduleWrite(player, () -> npcs.create(id, player.getLocation(), name))) {
            this.tell(player, "npcCreated", id);
        }
        this.open(player, MenuHolder.Type.NPCS, 0, null, null, MenuHolder.Type.MODULES);
    }

    /** Sets or clears an NPC's entity type from the prompt, then redraws its page. */
    void setNpcType(final Player player, final String id, final String rawType) {
        final Npcs npcs = ess.getNpcs();
        if (npcs.get(id) == null) {
            this.open(player, MenuHolder.Type.NPCS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        final String type = rawType == null ? "" : rawType.trim();
        final boolean clearing = type.isEmpty() || "default".equalsIgnoreCase(type);
        if (!clearing && !Npcs.isValidType(type)) {
            this.sayGui(player, "npc-bad-type", "type", type);
            this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
            return;
        }
        if (this.moduleWrite(player, () -> npcs.setType(id, clearing ? "" : type.toUpperCase(Locale.ENGLISH)))) {
            final String shown = clearing ? npcs.defaultType().name() : type.toUpperCase(Locale.ENGLISH);
            this.sayGui(player, "npc-type-set", "id", id, "type", shown);
        }
        this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
    }

    /** Renames an NPC from the prompt, then redraws its page. */
    void setNpcName(final Player player, final String id, final String rawName) {
        final String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            this.sayGui(player, "module-value-empty", "value", "name");
        } else if (this.moduleWrite(player, () -> ess.getNpcs().rename(id, name))) {
            this.tell(player, "npcRenamed", id);
        }
        this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
    }

    /** Sets or clears an NPC's click command from the prompt, then redraws its page. */
    void setNpcCommand(final Player player, final String id, final String rawCommand) {
        final String command = rawCommand == null ? "" : rawCommand.trim();
        final boolean clearing = command.isEmpty() || "none".equalsIgnoreCase(command) || "-".equals(command);
        if (this.moduleWrite(player, () -> ess.getNpcs().setCommand(id, clearing ? "" : command))) {
            if (clearing) {
                this.tell(player, "npcCommandCleared", id);
            } else {
                this.tell(player, "npcCommandSet", id, command);
            }
        }
        this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
    }

    /** Sets or clears an NPC's permission from the prompt, then redraws its page. */
    void setNpcPermission(final Player player, final String id, final String rawNode) {
        final String node = rawNode == null ? "" : rawNode.trim();
        final boolean clearing = node.isEmpty() || "none".equalsIgnoreCase(node) || "-".equals(node);
        if (this.moduleWrite(player, () -> ess.getNpcs().setPermission(id, clearing ? "" : node))) {
            if (clearing) {
                this.tell(player, "npcPermissionCleared", id);
            } else {
                this.tell(player, "npcPermissionSet", id, node);
            }
        }
        this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
    }

    /** Sets or clears an NPC's click cooldown from the prompt, then redraws its page. */
    void setNpcCooldown(final Player player, final String id, final String rawMillis) {
        final Npcs npcs = ess.getNpcs();
        final String text = rawMillis == null ? "" : rawMillis.trim();
        final boolean clearing = text.isEmpty() || "default".equalsIgnoreCase(text);
        int millis = -1;
        if (!clearing) {
            try {
                millis = Integer.parseInt(text);
            } catch (final NumberFormatException notANumber) {
                millis = -2;
            }
            if (millis < 0) {
                this.sayGui(player, "npc-bad-cooldown", "value", text);
                this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
                return;
            }
        }
        final int write = clearing ? -1 : millis;
        if (this.moduleWrite(player, () -> npcs.setCooldown(id, write))) {
            this.sayGui(player, "npc-cooldown-set", "id", id, "value", clearing ? "default" : millis + " ms");
        }
        this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
    }

    /** Deletes an NPC once the id has been typed back, then returns to the list. */
    void deleteNpc(final Player player, final String id, final String typed) {
        final String answer = typed == null ? "" : typed.trim();
        if (!id.equals(answer)) {
            this.sayGui(player, "module-delete-mismatch", "id", id);
            this.open(player, MenuHolder.Type.NPC_DETAIL, 0, id, null, MenuHolder.Type.NPCS);
            return;
        }
        if (this.moduleWrite(player, () -> ess.getNpcs().delete(id))) {
            this.tell(player, "npcDeleted", id);
        }
        this.open(player, MenuHolder.Type.NPCS, 0, null, null, MenuHolder.Type.MODULES);
    }

    /** The index after {@code line:} on a hologram page, or -1 when it is not a number. */
    private int lineIndex(final String entry) {
        try {
            return Integer.parseInt(entry.substring(HOLOGRAM_LINE_PREFIX.length()));
        } catch (final NumberFormatException notANumber) {
            return -1;
        }
    }

    /** What an NPC setting reads as on its page. */
    private String npcSettingText(final String entry, final Npc npc) {
        if ("type".equals(entry)) {
            return npc.getType().isEmpty() ? ess.getNpcs().defaultType().name() : npc.getType();
        }
        if ("name".equals(entry)) {
            return npc.getName();
        }
        if ("command".equals(entry)) {
            return npc.getCommand().isEmpty() ? "-" : npc.getCommand();
        }
        if ("permission".equals(entry)) {
            return npc.getPermission().isEmpty() ? "-" : npc.getPermission();
        }
        if ("cooldown".equals(entry)) {
            if (npc.getCooldownMs() < 0) {
                return configMessage("messages.npc-cooldown-default", "default ({ms} ms)")
                        .replace("{ms}", String.valueOf(ess.getNpcs().cooldownMs(npc)));
            }
            return configMessage("messages.npc-cooldown-ms", "{value} ms")
                    .replace("{value}", String.valueOf(npc.getCooldownMs()));
        }
        return "";
    }

    /** Runs one module store write and shows the store's refusal when the file refuses it. */
    private boolean moduleWrite(final Player player, final ModuleWrite write) {
        try {
            write.run();
            return true;
        } catch (final IllegalStateException refused) {
            this.refuse(player, this.message(player, "config-refused")
                    .replace("{reason}", String.valueOf(refused.getMessage())));
            return false;
        }
    }

    /** Asks for one or more values on behalf of a module screen and hands the answers to the screen. */
    private void promptModule(final Player player, final String hintKey, final List<String> prompts,
                              final PromptAnswer answer) {
        final boolean useSign = SignInputSupport.isAvailable();
        final PendingInput input = new PendingInput(null, null, null, prompts, new ArrayList<String>(),
                System.currentTimeMillis() + INPUT_TIMEOUT_MS, useSign, signLocation(player, 0),
                colorizeFor(player, message(player, hintKey)), answer);
        pendingInputs.put(player.getUniqueId(), input);
        prompt(player, input, prompts.get(0));
    }

    /** Sends one translated line from the command bundle, for a module edit's own success message. */
    private void tell(final Player player, final String key, final Object... args) {
        final User user = ess.getUser(player);
        if (user != null) {
            user.sendTl(key, args);
        }
    }

    /** Sends one menu message with its {@code {name}} placeholders filled from pairs. */
    private void sayGui(final Player player, final String key, final String... pairs) {
        String line = message(player, key);
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            line = line.replace("{" + pairs[index] + "}", pairs[index + 1]);
        }
        this.refuse(player, line);
    }

    /** One click on the kit list: the create row asks for an id and an item, an id opens its page. */
    private void kitSettingsClick(final Player player, final String entry) {
        if (MODULE_SETTINGS_ENTRY.equals(entry)) {
            this.openModuleSettingKeys(player, "kits");
            return;
        }
        if (MODULE_CREATE_ENTRY.equals(entry)) {
            this.promptModule(player, "kit-create-prompt", Arrays.asList("<id>", "<item>"),
                    (creator, answers) -> createKit(creator, answers.get(0), answers.get(1)));
            return;
        }
        this.open(player, MenuHolder.Type.KIT_SETTINGS_DETAIL, 0, entry, null, MenuHolder.Type.KIT_SETTINGS);
    }

    /** Creates a kit with one item and a zero delay, refusing a bad, duplicate or empty answer. */
    void createKit(final Player player, final String rawId, final String rawItem) {
        final String id = rawId == null ? "" : rawId.trim().toLowerCase(Locale.ENGLISH);
        if (id.isEmpty() || !id.matches("[a-z0-9_-]{1,32}")) {
            this.sayGui(player, "kit-bad-name", "name", rawId == null ? "" : rawId);
            this.open(player, MenuHolder.Type.KIT_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (ess.getKits().matchKit(id) != null) {
            this.sayGui(player, "kit-exists", "name", id);
            this.open(player, MenuHolder.Type.KIT_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        final String item = rawItem == null ? "" : rawItem.trim();
        if (item.isEmpty()) {
            this.sayGui(player, "module-value-empty", "value", "item");
            this.open(player, MenuHolder.Type.KIT_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (this.moduleWrite(player, () -> ess.getKits().addKit(id,
                Collections.singletonList(item), 0L))) {
            this.tell(player, "createdKit", id, 1, 0L);
        }
        this.open(player, MenuHolder.Type.KIT_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
    }

    /** One click on a kit's page: item rows and the actions that edit the kit. */
    private void kitDetailClick(final Player player, final MenuHolder holder, final String entry,
                                final ClickType click) {
        final String id = holder.getTarget();
        if (id == null || ess.getKits().matchKit(id) == null) {
            this.open(player, MenuHolder.Type.KIT_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (entry.startsWith(KIT_ITEM_PREFIX)) {
            final int index = this.kitItemIndex(entry);
            if (click == ClickType.RIGHT) {
                if (ess.getKits().kitItems(id).size() <= 1) {
                    this.sayGui(player, "kit-last-item");
                } else if (this.moduleWrite(player, () -> ess.getKits().removeKitLine(id, index))) {
                    this.sayGui(player, "kit-item-removed", "index", String.valueOf(index + 1));
                }
                this.open(player, MenuHolder.Type.KIT_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.KIT_SETTINGS);
                return;
            }
            this.promptModule(player, "kit-item-prompt", Collections.singletonList("<item>"),
                    (editor, answers) -> setKitItem(editor, id, index, answers.get(0)));
            return;
        }
        if ("additem".equals(entry)) {
            this.promptModule(player, "kit-additem-prompt", Collections.singletonList("<item>"),
                    (editor, answers) -> addKitItem(editor, id, answers.get(0)));
        } else if ("delay".equals(entry)) {
            this.promptModule(player, "kit-delay-prompt", Collections.singletonList("<seconds>"),
                    (editor, answers) -> setKitDelay(editor, id, answers.get(0)));
        } else if ("delete".equals(entry)) {
            this.promptModule(player, "module-delete-prompt", Collections.singletonList("<id>"),
                    (deleter, answers) -> deleteKit(deleter, id, answers.get(0)));
        }
    }

    /** Replaces one item line from the prompt, then redraws the kit's page. */
    void setKitItem(final Player player, final String id, final int index, final String rawItem) {
        final String item = rawItem == null ? "" : rawItem.trim();
        if (item.isEmpty()) {
            this.sayGui(player, "module-value-empty", "value", "item");
        } else if (this.moduleWrite(player, () -> ess.getKits().setKitLine(id, index, item))) {
            this.sayGui(player, "kit-item-set", "index", String.valueOf(index + 1));
        }
        this.open(player, MenuHolder.Type.KIT_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.KIT_SETTINGS);
    }

    /** Appends an item line from the prompt, then redraws the kit's page. */
    void addKitItem(final Player player, final String id, final String rawItem) {
        final String item = rawItem == null ? "" : rawItem.trim();
        if (item.isEmpty()) {
            this.sayGui(player, "module-value-empty", "value", "item");
        } else if (this.moduleWrite(player, () -> ess.getKits().addKitLine(id, item))) {
            this.sayGui(player, "kit-item-added", "id", id);
        }
        this.open(player, MenuHolder.Type.KIT_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.KIT_SETTINGS);
    }

    /** Writes the kit's cooldown from the prompt, refusing a negative or non-numeric answer. */
    void setKitDelay(final Player player, final String id, final String rawSeconds) {
        final String text = rawSeconds == null ? "" : rawSeconds.trim();
        long seconds;
        try {
            seconds = Long.parseLong(text);
        } catch (final NumberFormatException notANumber) {
            seconds = -1L;
        }
        if (seconds < 0L) {
            this.sayGui(player, "kit-bad-delay", "value", text);
        } else {
            final long parsed = seconds;
            if (this.moduleWrite(player, () -> ess.getKits().setKitDelay(id, parsed))) {
                this.tell(player, "kitDelaySet", id, String.valueOf(parsed));
            }
        }
        this.open(player, MenuHolder.Type.KIT_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.KIT_SETTINGS);
    }

    /** Deletes a kit once its name has been typed back, then returns to the list. */
    void deleteKit(final Player player, final String id, final String typed) {
        final String answer = typed == null ? "" : typed.trim();
        if (!id.equalsIgnoreCase(answer)) {
            this.sayGui(player, "module-delete-mismatch", "id", id);
            this.open(player, MenuHolder.Type.KIT_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.KIT_SETTINGS);
            return;
        }
        if (this.moduleWrite(player, () -> ess.getKits().removeKitIfPresent(id))) {
            this.tell(player, "deleteKit", id);
        }
        this.open(player, MenuHolder.Type.KIT_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
    }

    /** One click on the warp list: the create row asks for a name, a name opens its page. */
    private void warpSettingsClick(final Player player, final String entry) {
        if (MODULE_SETTINGS_ENTRY.equals(entry)) {
            this.openModuleSettingKeys(player, "warps");
            return;
        }
        if (MODULE_CREATE_ENTRY.equals(entry)) {
            this.promptModule(player, "warp-create-prompt", Collections.singletonList("<name>"),
                    (creator, answers) -> createWarp(creator, answers.get(0)));
            return;
        }
        this.open(player, MenuHolder.Type.WARP_SETTINGS_DETAIL, 0, entry, null, MenuHolder.Type.WARP_SETTINGS);
    }

    /** Creates a warp at the player's position, refusing an empty or duplicate name. */
    void createWarp(final Player player, final String rawName) {
        final Warps warps = ess.getWarps();
        final String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            this.sayGui(player, "warp-bad-name");
            this.open(player, MenuHolder.Type.WARP_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if (warps.isWarp(name)) {
            this.sayGui(player, "warp-exists", "name", name);
            this.open(player, MenuHolder.Type.WARP_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        try {
            warps.setWarp(name, player.getLocation());
            this.tell(player, "warpSet", name);
        } catch (final Exception refused) {
            this.refuse(player, this.message(player, "config-refused")
                    .replace("{reason}", String.valueOf(refused.getMessage())));
        }
        this.open(player, MenuHolder.Type.WARP_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
    }

    /** One click on a warp's page: each row asks for its field, or moves or deletes the warp. */
    private void warpDetailClick(final Player player, final MenuHolder holder, final String entry,
                                 final ClickType click) {
        final Warps warps = ess.getWarps();
        final String id = holder.getTarget();
        if (id == null || !warps.isWarp(id)) {
            this.open(player, MenuHolder.Type.WARP_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
            return;
        }
        if ("category".equals(entry)) {
            this.promptModule(player, "warp-category-prompt", Collections.singletonList("<category>"),
                    (editor, answers) -> setWarpCategory(editor, id, answers.get(0)));
        } else if ("permission".equals(entry)) {
            this.promptModule(player, "warp-permission-prompt", Collections.singletonList("<node>"),
                    (editor, answers) -> setWarpPermission(editor, id, answers.get(0)));
        } else if ("move".equals(entry)) {
            try {
                warps.setWarp(id, player.getLocation());
                this.tell(player, "warpSet", id);
            } catch (final Exception refused) {
                this.refuse(player, this.message(player, "config-refused")
                        .replace("{reason}", String.valueOf(refused.getMessage())));
            }
            this.open(player, MenuHolder.Type.WARP_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.WARP_SETTINGS);
        } else if ("delete".equals(entry)) {
            this.promptModule(player, "module-delete-prompt", Collections.singletonList("<name>"),
                    (deleter, answers) -> deleteWarp(deleter, id, answers.get(0)));
        }
    }

    /** Sets or clears a warp's category from the prompt, then redraws its page. */
    void setWarpCategory(final Player player, final String id, final String rawCategory) {
        final String category = rawCategory == null ? "" : rawCategory.trim();
        final boolean clearing = category.isEmpty() || "none".equalsIgnoreCase(category) || "-".equals(category);
        if (this.moduleWrite(player, () -> ess.getWarps().setWarpCategory(id, clearing ? "" : category))) {
            this.tell(player, "warpCategorySet", id, clearing ? "none" : category);
        }
        this.open(player, MenuHolder.Type.WARP_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.WARP_SETTINGS);
    }

    /** Sets or clears a warp's permission node from the prompt, then redraws its page. */
    void setWarpPermission(final Player player, final String id, final String rawNode) {
        final String node = rawNode == null ? "" : rawNode.trim();
        final boolean clearing = node.isEmpty() || "none".equalsIgnoreCase(node) || "-".equals(node);
        if (this.moduleWrite(player, () -> ess.getWarps().setWarpPermission(id, clearing ? "" : node))) {
            this.tell(player, "warpPermissionSet", id, clearing ? "none" : node);
        }
        this.open(player, MenuHolder.Type.WARP_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.WARP_SETTINGS);
    }

    /** Deletes a warp once its name has been typed back, then returns to the list. */
    void deleteWarp(final Player player, final String id, final String typed) {
        final String answer = typed == null ? "" : typed.trim();
        if (!id.equalsIgnoreCase(answer)) {
            this.sayGui(player, "module-delete-mismatch", "id", id);
            this.open(player, MenuHolder.Type.WARP_SETTINGS_DETAIL, 0, id, null, MenuHolder.Type.WARP_SETTINGS);
            return;
        }
        try {
            ess.getWarps().removeWarp(id);
            this.tell(player, "deleteWarp", id);
        } catch (final Exception refused) {
            this.refuse(player, this.message(player, "config-refused")
                    .replace("{reason}", String.valueOf(refused.getMessage())));
        }
        this.open(player, MenuHolder.Type.WARP_SETTINGS, 0, null, null, MenuHolder.Type.MODULES);
    }

    /** The index after {@code item:} on a kit page, or -1 when it is not a number. */
    private int kitItemIndex(final String entry) {
        try {
            return Integer.parseInt(entry.substring(KIT_ITEM_PREFIX.length()));
        } catch (final NumberFormatException notANumber) {
            return -1;
        }
    }

    private String orDash(final String value) {
        return value == null || value.isEmpty() ? "-" : value;
    }

    /** One change to a module's own file, which throws when the store refuses the write. */
    private interface ModuleWrite {
        void run();
    }

    /** One reward setting's value as the config file holds it, shown on the rewards screen. */
    private String configValue(final String path) {
        final Object value = ((dev.essence.core.Settings) this.ess.getSettings()).getConfig().get(path);
        return value == null ? "" : String.valueOf(value);
    }

    /**
     * Edits one reward setting through the config editor's prompt, so the write takes the same draft, validation,
     * reload and refusal path as the configs page.
     *
     * @param player who clicked
     * @param path the config path under {@code rewards:}
     */
    private void editRewardSetting(final Player player, final String path) {
        if (!this.mayEdit(player, "config.yml")) {
            return;
        }
        final ConfigDocument document;
        try {
            document = ess.getConfigEditor().open("config.yml");
        } catch (final ConfigCandidateException refused) {
            final CommandSource source = new CommandSource(ess, player);
            for (final ConfigProblem problem : refused.problems()) {
                source.sendTl("reloadFileRefused", "config.yml", problem.describe());
            }
            return;
        }
        this.documents.put(player.getUniqueId(), document);
        this.promptValue(player, "config.yml", path, -1);
    }

    /**
     * Claims the report a row names, for a holder of {@code essence.reports.manage}, and redraws the queue.
     *
     * <p>A row is only drawn from the statuses this staff member may see, so a click on a report outside that set
     * is refused like a missing row rather than answered.</p>
     */
    private void reportsClick(final Player player, final MenuHolder holder, final String entry) {
        final User user = ess.getUser(player);
        if (user == null || !user.isAuthorized("essence.reports.manage")) {
            this.refuseLikeCommand(player, user, "essence.reports.manage", "reports");
            return;
        }
        final Reports.Report report = ess.getReports().get(reportId(entry));
        if (report == null || !reportStatuses(user).contains(report.getStatus())) {
            open(player, MenuHolder.Type.REPORTS, holder.getPage(), null, null, MenuHolder.Type.MAIN);
            return;
        }
        if (!report.getStatus().isWaiting()) {
            user.sendTl("reportsResolved", String.valueOf(report.getId()), report.getStatus().id());
            open(player, MenuHolder.Type.REPORTS, holder.getPage(), null, null, MenuHolder.Type.MAIN);
            return;
        }
        if (report.getStatus() == Reports.Status.CLAIMED && report.getHandler().equalsIgnoreCase(user.getName())) {
            user.sendTl("reportsClaimed", String.valueOf(report.getId()));
            open(player, MenuHolder.Type.REPORTS, holder.getPage(), null, null, MenuHolder.Type.MAIN);
            return;
        }
        try {
            ess.getReports().setStatus(report.getId(), Reports.Status.CLAIMED, user.getName());
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("reports.yml refused the claim of report " + report.getId() + ": "
                    + refused.getMessage());
            user.sendTl("reportsNotSaved");
            return;
        }
        user.sendTl("reportsClaimed", String.valueOf(report.getId()));
        open(player, MenuHolder.Type.REPORTS, holder.getPage(), null, null, MenuHolder.Type.MAIN);
    }

    /**
     * Opens one ticket's page when it stands in a status this staff member may see; a ticket outside that set is not
     * opened, and the queue is redrawn as it stands.
     */
    private void openTicketDetail(final Player player, final MenuHolder holder, final String entry) {
        final User user = ess.getUser(player);
        final Tickets.Ticket ticket = ess.getTickets().get(ticketId(entry));
        if (user == null || ticket == null || !ticketStatuses(user).contains(ticket.getStatus())) {
            open(player, MenuHolder.Type.TICKETS, holder.getPage(), null, null, MenuHolder.Type.MAIN);
            return;
        }
        open(player, MenuHolder.Type.TICKET_DETAIL, holder.getPage(), entry, null, MenuHolder.Type.TICKETS);
    }

    /** One click on a ticket page: claim or close the ticket, then draw the page as it now stands. */
    private void ticketDetailClick(final Player player, final MenuHolder holder, final String entry) {
        final User user = ess.getUser(player);
        if (user == null || ticketStatuses(user).isEmpty()) {
            this.refuseLikeCommand(player, user, "essence.tickets.view", "ticket");
            return;
        }
        final Tickets.Ticket ticket = holder.getTarget() == null ? null
                : ess.getTickets().get(ticketId(holder.getTarget()));
        if (ticket == null || !ticketStatuses(user).contains(ticket.getStatus())) {
            open(player, MenuHolder.Type.TICKETS, holder.getPage(), null, null, MenuHolder.Type.MAIN);
            return;
        }
        if ("claim".equals(entry)) {
            if (!user.isAuthorized("essence.tickets.claim")) {
                this.refuseLikeCommand(player, user, "essence.tickets.claim", "ticket");
                return;
            }
            try {
                ess.getTickets().claim(ticket.getId(), user.getName());
            } catch (final IllegalStateException refused) {
                Essence.getWrappedLogger().severe("tickets.yml refused the claim of ticket " + ticket.getId() + ": "
                        + refused.getMessage());
                user.sendTl("ticketsNotSaved");
                return;
            }
            user.sendTl("ticketsClaimed", String.valueOf(ticket.getId()));
        } else if ("close".equals(entry)) {
            if (!user.isAuthorized("essence.tickets.close")) {
                this.refuseLikeCommand(player, user, "essence.tickets.close", "ticket");
                return;
            }
            try {
                ess.getTickets().close(ticket.getId(), user.getName());
            } catch (final IllegalStateException refused) {
                Essence.getWrappedLogger().severe("tickets.yml refused the close of ticket " + ticket.getId() + ": "
                        + refused.getMessage());
                user.sendTl("ticketsNotSaved");
                return;
            }
            user.sendTl("ticketsClosed", String.valueOf(ticket.getId()));
        }
        open(player, MenuHolder.Type.TICKET_DETAIL, holder.getPage(), String.valueOf(ticket.getId()), null,
                MenuHolder.Type.TICKETS);
    }

    /** The ticket id an entry names, or -1 when the text is not a number. */
    private static int ticketId(final String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (final RuntimeException notANumber) {
            return -1;
        }
    }

    /** The statuses a staff member may see: every status with {@code essence.tickets.view}, else one per node. */
    private static List<Tickets.Status> ticketStatuses(final User user) {
        final List<Tickets.Status> allowed = new ArrayList<>();
        if (user == null) {
            return allowed;
        }
        if (user.isAuthorized("essence.tickets.view")) {
            for (final Tickets.Status status : Tickets.Status.values()) {
                allowed.add(status);
            }
            return allowed;
        }
        for (final Tickets.Status status : Tickets.Status.values()) {
            if (user.isAuthorized("essence.tickets.view." + status.id())) {
                allowed.add(status);
            }
        }
        return allowed;
    }

    /** The statuses a staff member may see: every status with {@code essence.reports.view}, else one per node. */
    private static List<Reports.Status> reportStatuses(final User user) {
        final List<Reports.Status> allowed = new ArrayList<>();
        if (user == null) {
            return allowed;
        }
        if (user.isAuthorized("essence.reports.view")) {
            for (final Reports.Status status : Reports.Status.values()) {
                allowed.add(status);
            }
            return allowed;
        }
        for (final Reports.Status status : Reports.Status.values()) {
            if (user.isAuthorized("essence.reports.view." + status.id())) {
                allowed.add(status);
            }
        }
        return allowed;
    }

    private static int reportId(final String entry) {
        try {
            return Integer.parseInt(entry);
        } catch (final NumberFormatException notAnId) {
            return -1;
        }
    }

    /** Asks for a value for one path, or for a new entry of the list at that path. */
    private void promptValue(final Player player, final String documentId, final String path, final int index) {
        final ConfigDocument document = this.documents.get(player.getUniqueId());
        if (document == null || !document.id().equals(documentId)) {
            this.refuse(player, this.message(player, "invalid-entry"));
            return;
        }
        if (!this.mayEdit(player, documentId)) {
            return;
        }
        // The shared prompt, given a callback: a draft edit is an answer like a catalogue search is.
        final boolean useSign = SignInputSupport.isAvailable();
        final String label = index == ADD_ENTRY
                ? path + colorizeFor(player, configMessage("messages.config-new-entry-suffix", " (new entry)"))
                : path;
        final String token = "<" + label + ">";
        final List<String> prompts = Collections.singletonList(token);
        final PendingInput input = new PendingInput(null, documentId, null, prompts, new ArrayList<String>(),
                System.currentTimeMillis() + INPUT_TIMEOUT_MS, useSign, signLocation(player, 0), label,
                new PromptAnswer() {
                    @Override
                    public void accept(final Player editor, final List<String> answers) {
                        applyEdit(editor, documentId, path, index, answers.get(0));
                    }
                });
        pendingInputs.put(player.getUniqueId(), input);
        if (useSign) {
            // The sign editor cuts every line to 15 characters, so the full path and any new-entry suffix go in chat.
            this.scheduleMessage(player, colorizeFor(player,
                    configMessage("messages.input-prompt", "&eType {value} &8(or &ccancel&8)&e:"))
                    .replace("{value}", label).replace("{command}", label));
        }
        prompt(player, input, token);
    }

    /**
     * Removes one entry from the list the operator is looking at, and removes nothing when the file moved under it.
     *
     * <p>A removal is by position, so it is only safe against the list the page was drawn from: if the file has been
     * written since, the entry at this index is not the entry that was clicked, and removing it would take out a
     * neighbour the operator never saw. That is the corrupting mistake this screen can make, so it refuses, drops the
     * stale draft and draws the list the file actually holds.</p>
     */
    private void removeEntry(final Player player, final MenuHolder holder, final int index) {
        final ConfigDocument document = this.documents.get(player.getUniqueId());
        if (document == null || !this.mayEdit(player, document.id())) {
            return;
        }
        final String path = holder.getCategory();
        if (document.changedOnDisk()) {
            this.refuseMovedDraft(player, document, path);
            return;
        }
        document.removeEntry(path, index);
        if (!this.saveDocument(player, document, path)) {
            this.open(player, MenuHolder.Type.CONFIG_LIST, 0, document.id(), path, MenuHolder.Type.CONFIG_KEYS);
        }
    }

    /**
     * Refuses an edit whose file moved under the page, drops the stale draft and draws the file as it is now, so
     * the operator edits what is on disk rather than a tree that has already been overwritten once.
     *
     * @param player who is editing
     * @param document the stale draft
     * @param listPath the list the page stood on, or null when the page is the file's keys
     */
    private void refuseMovedDraft(final Player player, final ConfigDocument document, final String listPath) {
        this.say(player, "configEditFileMoved", document.id());
        if (listPath == null) {
            this.documents.remove(player.getUniqueId());
            this.openConfigDocument(player, document.id());
            return;
        }
        this.reopenList(player, document.id(), listPath);
    }

    /** Drops one player's draft and draws a list page again from the file as it now is. */
    private void reopenList(final Player player, final String documentId, final String path) {
        this.documents.remove(player.getUniqueId());
        this.openConfigDocument(player, documentId);
        final ConfigDocument reopened = this.documents.get(player.getUniqueId());
        if (reopened != null && reopened.id().equals(documentId)) {
            this.open(player, MenuHolder.Type.CONFIG_LIST, 0, documentId, path, MenuHolder.Type.CONFIG_KEYS);
        }
    }

    /** Writes one answered prompt into the draft, saves it, and opens the keys again with the outcome. */
    private void applyEdit(final Player player, final String documentId, final String path, final int index,
                           final String text) {
        final ConfigDocument document = this.documents.get(player.getUniqueId());
        if (document == null || !document.id().equals(documentId)) {
            this.refuse(player, this.message(player, "invalid-entry"));
            return;
        }
        if (!this.mayEdit(player, document.id())) {
            return;
        }
        // The draft holds the whole file as it was when the page opened, so every write is against that tree,
        // not only a removal by position: a stale save puts back a file somebody else has changed.
        if (document.changedOnDisk()) {
            this.refuseMovedDraft(player, document, index == -1 ? null : path);
            return;
        }
        if (index == ADD_ENTRY) {
            final String matched = existing(document.entries(path), text);
            if (matched != null) {
                this.say(player, "configEditDuplicate", matched);
                this.open(player, MenuHolder.Type.CONFIG_LIST, 0, document.id(), path,
                        MenuHolder.Type.CONFIG_KEYS);
                return;
            }
            document.addEntry(path, text);
        } else if (index >= 0) {
            document.setEntry(path, index, text);
        } else {
            document.setValue(path, text);
        }
        // Only a scalar goes back to the file's live values; an entry stays on the list it belongs to.
        final String listPath = index == -1 ? null : path;
        if (!this.saveDocument(player, document, listPath)) {
            final MenuHolder.Type page = listPath == null ? MenuHolder.Type.CONFIG_KEYS : MenuHolder.Type.CONFIG_LIST;
            this.open(player, page, 0, document.id(), listPath, MenuHolder.Type.CONFIG_FILES);
        }
    }

    /** The entry of a list that is the text already, which is what a duplicate add would double, or null. */
    private static String existing(final List<String> entries, final String text) {
        final String wanted = text == null ? "" : text.trim();
        for (final String entry : entries) {
            if (entry.trim().equals(wanted)) {
                return entry;
            }
        }
        return null;
    }

    /** Sends one translated message that carries a single argument the admin has to see verbatim. */
    private void say(final Player player, final String key, final String argument) {
        final User user = ess.getUser(player);
        if (user != null) {
            user.sendTl(key, argument);
        }
    }

    /**
     * Saves a draft and reports what happened. A refusal is the store's own verdict on the value before it was written,
     * so the message is the store's reason and the file was never touched.
     *
     * @param player who is editing
     * @param document the draft to save
     * @param listPath the list to draw again once the value is live, or null to show the file's live values
     * @return true when the value was written, backed up and reloaded
     */
    private boolean saveDocument(final Player player, final ConfigDocument document, final String listPath) {
        final ConfigReloadService reload = ess.getConfigReload();
        final List<ConfigProblem> refused = document.save(reload, new CommandSource(ess, player), reload.ids());
        if (refused.isEmpty()) {
            final User user = ess.getUser(player);
            if (user != null) {
                user.sendTl("configEditWritten", document.id());
            }
            // The swap runs a tick after the write, so the page is drawn from the store once it holds the new value: a
            // scalar edit lands on the live view, an entry edit back on the list it changed.
            Bukkit.getScheduler().runTaskLater(ess, new Runnable() {
                @Override
                public void run() {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (listPath == null) {
                        openConfigLive(player, document.targetId());
                    } else {
                        open(player, MenuHolder.Type.CONFIG_LIST, 0, document.id(), listPath,
                                MenuHolder.Type.CONFIG_KEYS);
                    }
                }
            }, 3L);
            return true;
        }
        for (final ConfigProblem problem : refused) {
            this.refuse(player, this.message(player, "config-refused").replace("{reason}", problem.describe()));
        }
        return false;
    }

    private boolean mayEdit(final Player player, final String documentId) {
        final User user = ess.getUser(player);
        final String node = ess.getConfigEditor().node(documentId);
        if (user != null && user.isAuthorized(node)) {
            return true;
        }
        this.refuseLikeCommand(player, user, node, "essence");
        return false;
    }

    /**
     * Opens the read-only view of one file: the keys the plugin is serving and their types, so an operator sees the
     * running values rather than the bytes. Gated on the same per-file node the editor uses, and a refusal is the
     * command layer's own.
     *
     * @param player who asked
     * @param id the file as the reload names it
     */
    private void openConfigLive(final Player player, final String id) {
        final User user = ess.getUser(player);
        final String node = ess.getConfigEditor().node(id);
        if (user == null || !user.isAuthorized(node)) {
            this.refuseLikeCommand(player, user, node, "essence");
            return;
        }
        this.open(player, MenuHolder.Type.CONFIG_LIVE, 0, id, null, MenuHolder.Type.CONFIG_FILES);
    }

    /** One file's state on the configs page, with the parser's own file-and-line when the last reload refused it. */
    private String configStateLore(final Player player, final String id) {
        final String state = colorizeFor(player, message(player, this.configBrowser.stateKey(id)));
        final String detail = this.configBrowser.stateDetail(id);
        if (detail.isEmpty()) {
            return state;
        }
        return state + "\n" + colorizeFor(player, message(player, "config-state-detail"))
                .replace("{detail}", this.condensed(detail));
    }

    /**
     * A value short enough to read on an item without lying about it: a long one is cut at a word boundary and says
     * how much was left out, so an operator knows the item is not showing the whole value.
     */
    private String condensed(final String value) {
        final int limit = 96;
        if (value == null) {
            return "";
        }
        if (value.length() <= limit) {
            return value;
        }
        final String head = value.substring(0, limit);
        final int space = head.lastIndexOf(' ');
        final String shown = space > limit / 2 ? head.substring(0, space) : head;
        return shown + configMessage("messages.config-condensed-suffix", " (+{count} chars)")
                .replace("{count}", String.valueOf(value.length() - shown.length()));
    }

    private void goBack(final Player player, final MenuHolder holder) {
        final MenuHolder.Type parent = holder.getParent();
        if (parent == MenuHolder.Type.CATEGORIES) {
            open(player, MenuHolder.Type.CATEGORIES, 0);
        } else if (holder.getType() == MenuHolder.Type.CONFIG_LIST) {
            // The keys page is drawn from the draft the list belongs to, so going back has to keep the file it names.
            open(player, MenuHolder.Type.CONFIG_KEYS, 0, holder.getTarget(), null, MenuHolder.Type.CONFIG_FILES);
        } else {
            open(player, parent, 0, null, holder.getCategory(), MenuHolder.Type.MAIN);
        }
    }

    private void openFromMain(final Player player, final String entry) {
        if ("commands".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.CATEGORIES, 0);
            return;
        }
        if ("economy".equalsIgnoreCase(entry)) {
            openEconomy(player, MenuHolder.Type.MAIN);
            return;
        }
        if ("settings".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.SETTINGS, 0, player.getName(), null, MenuHolder.Type.MAIN);
            return;
        }
        if ("exp".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.EXP, 0, player.getName(), null, MenuHolder.Type.MAIN);
            return;
        }
        if ("info".equalsIgnoreCase(entry)) {
            openPlayers(player, PURPOSE_INFO, MenuHolder.Type.MAIN);
            return;
        }
        if ("mail".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.MAIL, 0, null, null, MenuHolder.Type.MAIN);
            return;
        }
        if ("worlds".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.WORLDS, 0, null, null, MenuHolder.Type.MAIN);
            return;
        }
        if ("rewards".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.REWARDS, 0, null, null, MenuHolder.Type.MAIN);
            return;
        }
        if ("reports".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.REPORTS, 0, null, null, MenuHolder.Type.MAIN);
            return;
        }
        if ("tickets".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.TICKETS, 0, null, null, MenuHolder.Type.MAIN);
            return;
        }
        if ("quests".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.QUESTS, 0, null, null, MenuHolder.Type.MAIN);
            return;
        }
        if ("staff".equalsIgnoreCase(entry)) {
            ((Essence) ess).getAnticheat().openStaff(player, 0);
            return;
        }
        if ("modules".equalsIgnoreCase(entry)) {
            open(player, MenuHolder.Type.MODULES, 0, null, null, MenuHolder.Type.MAIN);
            return;
        }
        for (final MenuHolder.Type type : MenuHolder.Type.values()) {
            if (type.name().equalsIgnoreCase(entry) && isPlayerListOrDynamic(type)) {
                open(player, type, 0);
                return;
            }
        }
        openCategory(player, entry.toLowerCase(Locale.ROOT));
    }

    private static boolean isPlayerListOrDynamic(final MenuHolder.Type type) {
        return type == MenuHolder.Type.HOMES || type == MenuHolder.Type.WARPS
                || type == MenuHolder.Type.KITS || type == MenuHolder.Type.TELEPORT
                || type == MenuHolder.Type.PLAYERS || type == MenuHolder.Type.WARNINGS
                || type == MenuHolder.Type.EXP;
    }

    /**
     * The economy family: a balance page per player for whoever may run /eco, and the command list
     * the family showed before for everyone else, so /menu economy still lists balance and pay.
     */
    public void openEconomy(final Player player, final MenuHolder.Type parent) {
        if (mayManageEconomy(ess.getUser(player))) {
            openPlayers(player, PURPOSE_ECONOMY, parent);
        } else {
            open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.ECONOMY, parent);
        }
    }

    /**
     * The player picker. Every screen that needs "a player" opens this one and reads the choice back
     * from {@link #openChosenPlayer}, so the list is written once rather than per feature.
     */
    public void openPlayers(final Player player, final String purpose, final MenuHolder.Type parent) {
        open(player, MenuHolder.Type.PLAYERS, 0, null, purpose, parent);
    }

    /**
     * Asks for a name on the menu's own prompt, then shows what matches. The prompt is the one the
     * command entries use: a sign editor where the server offers it, chat otherwise.
     */
    public void openSearch(final Player player, final String purpose, final MenuHolder.Type parent) {
        final List<String> prompts = Collections.singletonList(SEARCH_TOKEN);
        final boolean useSign = SignInputSupport.isAvailable();
        final PendingInput input = new PendingInput(null, null, null, prompts, new ArrayList<String>(),
                System.currentTimeMillis() + INPUT_TIMEOUT_MS, useSign, signLocation(player, 0),
                colorizeFor(player, message(player, "search-command")),
                new PromptAnswer() {
                    @Override
                    public void accept(final Player searcher, final List<String> answers) {
                        openSearchResults(searcher, answers.get(0), purpose, parent);
                    }
                });
        pendingInputs.put(player.getUniqueId(), input);
        prompt(player, input, prompts.get(0));
    }

    /**
     * Opens the result page, or says plainly that nothing matched and leaves the picker in reach.
     * Package-private so a test can run the answer without ticking the server.
     */
    void openSearchResults(final Player player, final String prefix, final String purpose,
                           final MenuHolder.Type parent) {
        if (prefix == null || prefix.trim().isEmpty()) {
            refuse(player, message(player, "search-empty"));
            open(player, MenuHolder.Type.PLAYERS, 0, null, purpose, parent);
            return;
        }
        if (searchEntries(player, prefix).isEmpty()) {
            refuse(player, message(player, "search-no-match").replace("{prefix}", prefix));
            open(player, MenuHolder.Type.PLAYERS, 0, null, purpose, parent);
            return;
        }
        open(player, MenuHolder.Type.SEARCH, 0, prefix, purpose, parent);
    }

    /**
     * Names starting with the prefix, online first-listed and stored users behind them, capped at one
     * page so a one-letter prefix cannot build a list nobody can navigate.
     */
    private List<String> searchEntries(final Player player, final String prefix) {
        final String needle = prefix == null ? "" : prefix.trim().toLowerCase(Locale.ENGLISH);
        final List<String> matches = new ArrayList<>();
        final Set<String> online = new HashSet<>();
        for (final Player candidate : Bukkit.getOnlinePlayers()) {
            if (!isVisible(player, candidate)) {
                continue;
            }
            final String name = candidate.getName();
            online.add(name.toLowerCase(Locale.ENGLISH));
            if (matches.size() < MenuHolder.PAGE_SIZE && name.toLowerCase(Locale.ENGLISH).startsWith(needle)) {
                matches.add(name);
            }
        }
        for (final Map.Entry<String, UUID> stored : ess.getUsers().getNameCache().entrySet()) {
            if (matches.size() >= MenuHolder.PAGE_SIZE) {
                break;
            }
            final String lower = stored.getKey().toLowerCase(Locale.ENGLISH);
            if (online.contains(lower) || !lower.startsWith(needle)) {
                continue;
            }
            matches.add(OFFLINE_PREFIX + storedName(stored.getKey(), stored.getValue()));
        }
        Collections.sort(matches, String.CASE_INSENSITIVE_ORDER);
        return matches;
    }

    /**
     * The name a stored account is known by. The name cache is keyed by the name a lookup uses, which is
     * sanitized — lowercased, and with some characters replaced — so the name the server knows the
     * account by wins, and the key is only the fallback for an account the server has never named.
     */
    private static String storedName(final String cached, final UUID uuid) {
        final String known = Bukkit.getOfflinePlayer(uuid).getName();
        return known == null || known.isEmpty() ? cached : known;
    }

    /** The player name an entry names, which for a stored user is behind the offline marker. */
    private static String entryName(final String entry) {
        return entry.startsWith(OFFLINE_PREFIX) ? entry.substring(OFFLINE_PREFIX.length()) : entry;
    }

    /** Hands a chosen player to the screen its picker was opened for. */
    private void openChosenPlayer(final Player player, final String name, final String purpose,
                                  final MenuHolder.Type parent) {
        if (PURPOSE_ECONOMY.equals(purpose)) {
            open(player, MenuHolder.Type.ECONOMY_PLAYER, 0, name, null, parent);
        } else {
            openPlayerDetail(player, name, parent);
        }
    }

    /** Whether /eco would run for this user, asked on the entry that leads to its actions. */
    private boolean mayManageEconomy(final User user) {
        final GuiCommand action = GuiCommandRegistry.get("player:" + ECONOMY_ACTION_IDS.get(0));
        return action != null && canUse(user, action, null);
    }

    /** The worlds the server has loaded and the ones whose entry the file records, as /world list names them. */
    private List<String> worldNames() {
        final List<String> names = new ArrayList<>();
        for (final World world : this.ess.getServer().getWorlds()) {
            names.add(world.getName());
        }
        for (final String recorded : this.ess.getWorlds().getEntries().keySet()) {
            if (!names.contains(recorded)) {
                names.add(recorded);
            }
        }
        Collections.sort(names);
        return names;
    }

    /** A world's lore on the list: its kind, whether it is loaded, who is in it, and whether it is the default. */
    private String worldLore(final Player player, final String worldName) {
        final World world = ess.getServer().getWorld(worldName);
        final WorldEntry entry = this.ess.getWorlds().getEntry(worldName);
        final World.Environment type = world != null ? world.getEnvironment()
                : entry == null ? World.Environment.NORMAL : entry.type();
        final List<String> lines = new ArrayList<>();
        lines.add(colorizeFor(player, message(player, "world-list-type")).replace("{type}", type.name()));
        lines.add(colorizeFor(player, message(player, world == null ? "world-list-unloaded" : "world-list-loaded")));
        lines.add(colorizeFor(player, message(player, "world-list-players"))
                .replace("{count}", Integer.toString(world == null ? 0 : world.getPlayers().size())));
        if (worldName.equals(this.ess.getWorlds().getDefaultWorldName())) {
            lines.add(colorizeFor(player, message(player, "world-list-default")));
        }
        lines.add(colorizeFor(player, message(player, "world-list-hint")));
        final StringBuilder lore = new StringBuilder();
        for (final String line : lines) {
            if (lore.length() > 0) {
                lore.append('\n');
            }
            lore.append(line);
        }
        return lore.toString();
    }

    /**
     * Whether a screen shows the world data, which sits behind {@code /world} as well as its own command's node:
     * the dispatcher asks for {@code essence.world} before any sub-command runs, so a screen that opened without it
     * would refuse every click it offers.
     */
    private static boolean isWorldScreen(final MenuHolder.Type type) {
        return type == MenuHolder.Type.WORLDS
                || type == MenuHolder.Type.WORLD_DETAIL;
    }

    /**
     * Refuses a world screen to a viewer who may not run {@code /world} at all, in the line the dispatcher sends for
     * that node - which is not the {@code Error:} form a sub-command's own require produces.
     */
    private void refuseWorldBase(final Player player, final User user) {
        if (user == null) {
            refuse(player, colorizeFor(player, message(player, "no-permission")));
            return;
        }
        user.sendTl("noPerm", "essence.world");
    }

    /**
     * Refuses a screen action in the words a command uses for the same node: a TranslatableException sent through
     * the same error path as the command's own noPerm, so the two read identically character for character.
     *
     * @param player the viewer
     * @param user the viewer as a user, or null
     * @param node the node that was missing
     * @param label the command label the debug log names, which is the command that owns the node where one does
     */
    private void refuseLikeCommand(final Player player, final User user, final String node, final String label) {
        if (user == null) {
            refuse(player, colorizeFor(player, message(player, "no-permission")));
            return;
        }
        ess.showError(user.getSource(), new TranslatableException("noPerm", node), label);
    }

    /**
     * One click on a per-world page. Every setting is a {@code /world settings} line, so the value written, the
     * refusal for a value the store will not take and the message afterwards are the command's own.
     */
    private void worldSettingClick(final Player player, final MenuHolder holder, final String entry,
                                   final ClickType click) {
        final String worldName = holder.getTarget();
        if (worldName == null) {
            return;
        }
        if (WORLD_DELETE_ENTRY.equals(entry)) {
            this.openWorldDelete(player, worldName);
            return;
        }
        final String command = this.worldSettingCommand(player, worldName, entry, click);
        if (command == null) {
            return;
        }
        player.performCommand(command);
        final User user = ess.getUser(player);
        if (user != null && user.isAuthorized("essence.world.settings")) {
            open(player, MenuHolder.Type.WORLD_DETAIL, 0, worldName, null, MenuHolder.Type.WORLDS);
        }
    }

    /** The {@code /world settings} line a click on one setting stands for, or null when that click does nothing. */
    private String worldSettingCommand(final Player player, final String worldName, final String entry,
                                       final ClickType click) {
        final boolean right = click == ClickType.RIGHT;
        if ("spawn".equals(entry)) {
            // /world settings <world> spawn takes the sender's own position and refuses when they are elsewhere.
            return right ? null : "world settings " + worldName + " spawn";
        }
        if (WORLD_GAMEMODE_ENFORCE.equals(entry)) {
            final String value = right ? null : this.worldGamemodeSwitch(player, worldName);
            return value == null ? null : "world settings " + worldName + " " + WORLD_GAMEMODE + " " + value;
        }
        final String value = this.worldSettingValue(player, worldName, entry, right);
        return value == null ? null : "world settings " + worldName + " " + entry + " " + value;
    }

    /** The value the next click writes, read from what the world has now. */
    private String worldSettingValue(final Player player, final String worldName, final String entry,
                                     final boolean right) {
        if ("difficulty".equals(entry)) {
            return right ? UNCHANGED_VALUE : nextAfter(DIFFICULTIES, this.worldDifficulty(worldName));
        }
        if ("pvp".equals(entry)) {
            return right ? UNCHANGED_VALUE : Boolean.toString(!Boolean.TRUE.equals(this.worldPvp(worldName)));
        }
        if ("keep-spawn-loaded".equals(entry)) {
            return right ? UNCHANGED_VALUE
                    : Boolean.toString(!Boolean.TRUE.equals(this.worldKeepSpawnLoaded(worldName)));
        }
        if ("view-distance".equals(entry)) {
            return right ? UNCHANGED_VALUE : Integer.toString(nextViewDistance(this.worldViewDistance(worldName)));
        }
        if (WORLD_GAMEMODE.equals(entry)) {
            final GameMode recorded = this.worldGamemode(worldName);
            if (right) {
                return "off";
            }
            return nextAfter(Arrays.asList(GameMode.values()), recorded == null ? player.getGameMode() : recorded);
        }
        return null;
    }

    /**
     * What the enforce switch writes: {@code off} to stop enforcing, or the mode to enforce.
     *
     * @param player the viewer, whose own gamemode is offered when the file records none
     * @param worldName the world the page is about
     * @return the value, never null
     */
    private String worldGamemodeSwitch(final Player player, final String worldName) {
        final WorldEntry entry = this.ess.getWorlds().getEntry(worldName);
        if (entry != null && entry.settings().gamemodeEnforced()) {
            return "off";
        }
        final GameMode recorded = entry == null ? null : entry.settings().gamemode();
        return (recorded == null ? player.getGameMode() : recorded).name();
    }

    /** The next value after the current one, wrapping to the first so a click always writes something usable. */
    private static String nextAfter(final List<? extends Enum<?>> values, final Enum<?> current) {
        final int index = current == null ? -1 : values.indexOf(current);
        return values.get((index + 1) % values.size()).name();
    }

    /** The next view distance a world can be set to, which keeps every click inside what the store accepts. */
    private static int nextViewDistance(final int current) {
        for (final Integer candidate : VIEW_DISTANCES) {
            if (candidate.intValue() > current) {
                return candidate.intValue();
            }
        }
        return VIEW_DISTANCES.get(0).intValue();
    }

    /** The difficulty the world has now: the live one when it is loaded, and what the file records otherwise. */
    private Difficulty worldDifficulty(final String worldName) {
        final World world = ess.getServer().getWorld(worldName);
        if (world != null) {
            return world.getDifficulty();
        }
        final WorldEntry entry = this.ess.getWorlds().getEntry(worldName);
        return entry == null ? null : entry.settings().difficulty();
    }

    /** Whether players may fight each other, read from the world when it is loaded and from the file otherwise. */
    private Boolean worldPvp(final String worldName) {
        final World world = ess.getServer().getWorld(worldName);
        if (world != null) {
            return Boolean.valueOf(world.getPVP());
        }
        final WorldEntry entry = this.ess.getWorlds().getEntry(worldName);
        return entry == null ? null : entry.settings().pvp();
    }

    /** Whether the world holds its spawn chunk, read from the world when it is loaded and from the file otherwise. */
    @SuppressWarnings("deprecation")
    private Boolean worldKeepSpawnLoaded(final String worldName) {
        final World world = ess.getServer().getWorld(worldName);
        if (world != null) {
            return Boolean.valueOf(world.getKeepSpawnInMemory());
        }
        final WorldEntry entry = this.ess.getWorlds().getEntry(worldName);
        return entry == null ? null : entry.keepSpawnLoadedSetting();
    }

    /** The view distance the world has now, or -1 when neither the world nor the file names one. */
    private int worldViewDistance(final String worldName) {
        final World world = ess.getServer().getWorld(worldName);
        if (world != null) {
            return world.getViewDistance();
        }
        final WorldEntry entry = this.ess.getWorlds().getEntry(worldName);
        return entry == null ? -1 : entry.settings().viewDistance();
    }

    /** The gamemode the file records for a world, or null when it records none. */
    private GameMode worldGamemode(final String worldName) {
        final WorldEntry entry = this.ess.getWorlds().getEntry(worldName);
        return entry == null ? null : entry.settings().gamemode();
    }

    /** Where a world spawns now, as the coordinates /world info prints, or null when nothing is known. */
    private String worldSpawnPoint(final String worldName) {
        final World world = ess.getServer().getWorld(worldName);
        if (world != null) {
            return point(world.getSpawnLocation());
        }
        final WorldEntry entry = this.ess.getWorlds().getEntry(worldName);
        final WorldSpawn spawn = entry == null ? null : entry.settings().spawn();
        return spawn == null ? null
                : String.format(Locale.ENGLISH, "%.1f, %.1f, %.1f", spawn.x(), spawn.y(), spawn.z());
    }

    private static String point(final Location location) {
        return location == null ? null
                : String.format(Locale.ENGLISH, "%.1f, %.1f, %.1f", location.getX(), location.getY(), location.getZ());
    }

    /** One setting's lore: the value the world has now, and what a click does with it. */
    private String worldSettingLore(final Player player, final String worldName, final String entry) {
        final String head = colorizeFor(player, message(player, "world-setting-" + entry + "-hint"))
                .replace("{value}", this.worldSettingDisplay(player, worldName, entry));
        final String action = colorizeFor(player, message(player, "world-setting-" + entry + "-action"));
        return action.isEmpty() ? head : head + "\n" + action;
    }

    /** The value a setting reads as now, which is "unchanged" for one the file does not name. */
    private String worldSettingDisplay(final Player player, final String worldName, final String entry) {
        if ("difficulty".equals(entry)) {
            final Difficulty difficulty = this.worldDifficulty(worldName);
            return difficulty == null ? message(player, "world-value-unchanged") : difficulty.name();
        }
        if ("pvp".equals(entry)) {
            return this.worldFlag(player, this.worldPvp(worldName));
        }
        if ("view-distance".equals(entry)) {
            final int distance = this.worldViewDistance(worldName);
            return distance < 0 ? message(player, "world-value-unchanged") : Integer.toString(distance);
        }
        if ("keep-spawn-loaded".equals(entry)) {
            return this.worldFlag(player, this.worldKeepSpawnLoaded(worldName));
        }
        if ("spawn".equals(entry)) {
            final String spawn = this.worldSpawnPoint(worldName);
            return spawn == null ? message(player, "world-value-unchanged") : spawn;
        }
        if (WORLD_GAMEMODE.equals(entry)) {
            final GameMode recorded = this.worldGamemode(worldName);
            return recorded == null ? message(player, "world-value-unchanged") : recorded.name();
        }
        if (WORLD_GAMEMODE_ENFORCE.equals(entry)) {
            final WorldEntry worldEntry = this.ess.getWorlds().getEntry(worldName);
            final boolean enforced = worldEntry != null && worldEntry.settings().gamemodeEnforced();
            return message(player, enforced ? "world-value-on" : "world-value-off");
        }
        return message(player, "world-value-unchanged");
    }

    private String worldFlag(final Player player, final Boolean value) {
        if (value == null) {
            return message(player, "world-value-unchanged");
        }
        return message(player, value.booleanValue() ? "world-value-on" : "world-value-off");
    }

    /**
     * Asks for a world's name and hands it to {@code /world create} with that command's defaults, so the world that
     * is made, and every refusal on the way there, is the command's own.
     */
    void openWorldCreate(final Player player) {
        final User user = ess.getUser(player);
        if (user == null || !user.isAuthorized("essence.world.create")) {
            this.refuseLikeCommand(player, user, "essence.world.create", "world");
            return;
        }
        final List<String> prompts = Collections.singletonList(SEARCH_TOKEN);
        final boolean useSign = SignInputSupport.isAvailable();
        final PendingInput input = new PendingInput(null, null, null, prompts, new ArrayList<String>(),
                System.currentTimeMillis() + INPUT_TIMEOUT_MS, useSign, signLocation(player, 0),
                colorizeFor(player, message(player, "world-create-command")),
                new PromptAnswer() {
                    @Override
                    public void accept(final Player creator, final List<String> answers) {
                        runWorldCreate(creator, answers.get(0));
                    }
                });
        pendingInputs.put(player.getUniqueId(), input);
        prompt(player, input, prompts.get(0));
    }

    /**
     * Creates the world whose name was typed. Package-private so a test can run an answer without ticking the
     * server.
     *
     * @param player who answered the prompt
     * @param name the world name as typed
     */
    void runWorldCreate(final Player player, final String name) {
        final String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            refuse(player, colorizeFor(player, message(player, "world-create-empty")));
            open(player, MenuHolder.Type.WORLDS, 0);
            return;
        }
        player.performCommand("world create " + trimmed + " " + WORLD_CREATE_TYPE);
        open(player, MenuHolder.Type.WORLDS, 0);
    }

    /**
     * Asks for the world's name to be typed back before deleting it: a delete that ran on one click is a mis-click
     * away from moving a world's folder into the trash.
     *
     * @param player who clicked delete
     * @param worldName the world the page is about
     */
    void openWorldDelete(final Player player, final String worldName) {
        final User user = ess.getUser(player);
        if (user == null || !user.isAuthorized("essence.world.delete")) {
            this.refuseLikeCommand(player, user, "essence.world.delete", "world");
            return;
        }
        final List<String> prompts = Collections.singletonList(SEARCH_TOKEN);
        final boolean useSign = SignInputSupport.isAvailable();
        final String hint = colorizeFor(player, message(player, "world-delete-command")).replace("{world}", worldName);
        final PendingInput input = new PendingInput(null, worldName, null, prompts, new ArrayList<String>(),
                System.currentTimeMillis() + INPUT_TIMEOUT_MS, useSign, signLocation(player, 0), hint,
                new PromptAnswer() {
                    @Override
                    public void accept(final Player deleter, final List<String> answers) {
                        runWorldDelete(deleter, worldName, answers.get(0));
                    }
                });
        pendingInputs.put(player.getUniqueId(), input);
        prompt(player, input, prompts.get(0));
    }

    /**
     * Deletes the world whose name was typed back, through {@code /world delete}, so the refusals (the default
     * world, players standing in it, a home or warp still pointing at it) and the move into the worlds-trash folder
     * stay the command's. The menu never passes {@code -f}: an operator who has cleared a refusal runs it there.
     *
     * @param player who answered the prompt
     * @param worldName the world the page was about
     * @param typed what was typed, which must be that world's name
     */
    void runWorldDelete(final Player player, final String worldName, final String typed) {
        final String answer = typed == null ? "" : typed.trim();
        if (!worldName.equals(answer)) {
            refuse(player, colorizeFor(player, message(player, "world-delete-mismatch")).replace("{world}", worldName));
            open(player, MenuHolder.Type.WORLD_DETAIL, 0, worldName, null, MenuHolder.Type.WORLDS);
            return;
        }
        player.performCommand("world delete " + worldName);
        open(player, MenuHolder.Type.WORLDS, 0);
    }

    private void startCommand(final Player player, final GuiCommand command, final String target, final ClickType click) {
        startCommand(player, command, target, null, click);
    }

    /**
     * Runs one entry. {@code entry} is the row the screen stood on when the row's arguments name that row, as an
     * inbox's per-message delete does; it is never a player, so it is not passed to {@link #canUse} as a target.
     */
    private void startCommand(final Player player, final GuiCommand command, final String target, final String entry,
                              final ClickType click) {
        final User user = ess.getUser(player);
        if (!canUse(user, command, target)) {
            final String node = command.getPermissionNode();
            if (node != null && user != null) {
                user.sendTl("noPerm", node);
            } else {
                player.sendMessage(colorizeFor(player, message(player, "no-permission")));
            }
            return;
        }
        final UUID uuid = player.getUniqueId();
        final String key = command.getId() + "|" + (target == null ? "" : target) + "|" + (entry == null ? "" : entry);
        final PendingAction previous = pendingConfirms.get(uuid);
        final long now = System.currentTimeMillis();
        final boolean confirmed = previous != null && previous.key.equals(key)
                && previous.at > 0 && now - previous.at <= CONFIRM_WINDOW_MS;
        if (command.isConfirm() && !confirmed) {
            pendingConfirms.put(uuid, new PendingAction(key, now));
            notify(player, colorizeFor(player, message(player, "confirm-action")
                    .replace("{command}", command.getId())
                    .replace("{target}", target == null ? "" : target)));
            return;
        }
        pendingConfirms.remove(uuid);

        final List<String> prompts = new ArrayList<>();
        for (final String token : command.getArguments()) {
            if (GuiCommand.isPrompt(token)) {
                prompts.add(token);
            }
        }
        if (prompts.isEmpty()) {
            runCommand(player, command, target, entry, Collections.<String>emptyList());
            return;
        }
        if (target == null && command.getArguments().contains("{player}")) {
            player.sendMessage(colorizeFor(player, message(player, "invalid-entry")));
            return;
        }
        final boolean useSign = SignInputSupport.isAvailable();
        final Location signLocation = useSign ? signLocation(player, 0) : null;
        final PendingInput input = new PendingInput(command, target, entry, prompts, new ArrayList<String>(),
                System.currentTimeMillis() + INPUT_TIMEOUT_MS, useSign, signLocation,
                "/" + command.getId() + (target == null ? "" : " " + target), null);
        pendingInputs.put(uuid, input);
        prompt(player, input, prompts.get(0));
    }

    /**
     * Consumes a chat message as the answer to a pending menu prompt.
     * Called from the async chat event; all Bukkit API access is scheduled.
     */
    public boolean handleChat(final Player player, final String message) {
        final UUID uuid = player.getUniqueId();
        final PendingInput input = pendingInputs.get(uuid);
        if (input == null) {
            return false;
        }
        SignInputSupport.restore(player);
        final String answer = message == null ? "" : message.trim();
        if ("cancel".equalsIgnoreCase(answer)) {
            pendingInputs.remove(uuid);
            scheduleMessage(player, colorizeFor(player, configMessage("messages.input-cancelled", "&cInput cancelled.")));
            return true;
        }
        final List<String> answers = new ArrayList<>(input.answers);
        answers.add(answer);
        if (answers.size() < input.prompts.size()) {
            final Location nextLocation = input.useSign ? signLocation(player, answers.size()) : null;
            final PendingInput next = new PendingInput(input.command, input.target, input.entry, input.prompts, answers,
                    System.currentTimeMillis() + INPUT_TIMEOUT_MS, input.useSign, nextLocation, input.hint,
                    input.answer);
            pendingInputs.put(uuid, next);
            prompt(player, next, input.prompts.get(answers.size()));
            return true;
        }
        pendingInputs.remove(uuid);
        Bukkit.getScheduler().runTask(ess, new Runnable() {
            @Override
            public void run() {
                if (input.answer != null) {
                    input.answer.accept(player, answers);
                } else {
                    runCommand(player, input.command, input.target, input.entry, answers);
                }
            }
        });
        return true;
    }

    /** Each prompt step uses a different block so stale client text cannot leak. */
    private static Location signLocation(final Player player, final int step) {
        final Location location = player.getLocation().clone();
        location.setY(location.getY() + 2);
        location.add(0, 0, step);
        return location;
    }

    /** Answers arrive from a virtual sign editor on Paper, or from chat as a fallback. */
    public boolean handleSignInput(final Player player, final String text) {
        return handleChat(player, text);
    }

    public boolean hasPendingSignInput(final Player player) {
        final PendingInput input = pendingInputs.get(player.getUniqueId());
        return input != null && input.useSign;
    }

    private void prompt(final Player player, final PendingInput input, final String token) {
        final String name = GuiCommand.promptName(token);
        final boolean useSign = input.useSign && SignInputSupport.isAvailable();
        final String key = useSign ? "messages.sign-prompt" : "messages.input-prompt";
        final String def = useSign ? "&eEnter {value} for &6{command} &eon the sign &8(&7type &ccancel &7to abort&8)"
                : "&eType {value} &8(or &ccancel&8)&e:";
        final String command = input.hint;
        final String text = colorizeFor(player, configMessage(key, def).replace("{value}", name)
                .replace("{command}", command));
        Bukkit.getScheduler().runTask(ess, new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                if (useSign) {
                    // The question is shown on the sign itself; no chat message.
                    closeMenuIfOpen(player);
                    if (ess.getSettings().isDebug()) {
                        ess.getLogger().info("[Essence] Opening sign input for " + player.getName()
                                + " (" + name + ")");
                    }
                    SignInputSupport.open(player, name, command, input.signLocation, colorizeFor(player,
                            configMessage("messages.sign-unavailable",
                                    "&cSign editor unavailable — type the answer in chat instead.")));
                } else {
                    player.sendMessage(text);
                }
            }
        });
    }

    /** Confirmation hints go to the action bar so the chest GUI cannot cover them. */
    private void notify(final Player player, final String message) {
        try {
            Player.class.getMethod("sendActionBar", Component.class).invoke(player, Component.text(message));
        } catch (final Throwable ignored) {
            player.sendMessage(message);
        }
    }

    /**
     * Sends a refusal to chat rather than the action bar: a reason an admin has to act on cannot vanish after three
     * seconds, and the action bar is where the menu puts acknowledgements.
     */
    private void refuse(final Player player, final String message) {
        player.sendMessage(this.colorizeFor(player, message));
    }

    private void scheduleMessage(final Player player, final String message) {
        Bukkit.getScheduler().runTask(ess, new Runnable() {
            @Override
            public void run() {
                if (player.isOnline()) {
                    player.sendMessage(message);
                }
            }
        });
    }

    private void expireInputs() {
        final long now = System.currentTimeMillis();
        for (final Map.Entry<UUID, PendingInput> entry : pendingInputs.entrySet()) {
            final PendingInput input = entry.getValue();
            if (now <= input.expiresAt) {
                continue;
            }
            if (pendingInputs.remove(entry.getKey(), input)) {
                final Player player = Bukkit.getPlayer(entry.getKey());
                if (player != null) {
                    SignInputSupport.restore(player);
                    player.sendMessage(colorizeFor(player, configMessage("messages.input-timeout", "&cInput timed out.")));
                }
            }
        }
    }

    /**
     * Builds and dispatches the command a finished prompt describes, exactly once and as the player.
     * Package-private so a test can run a completed answer without ticking the server.
     */
    void runCommand(final Player player, final GuiCommand command, final String target, final List<String> answers) {
        runCommand(player, command, target, null, answers);
    }

    void runCommand(final Player player, final GuiCommand command, final String target, final String entry,
                    final List<String> answers) {
        final List<String> arguments = new ArrayList<>();
        int answerIndex = 0;
        for (final String token : command.getArguments()) {
            if ("{player}".equals(token) || "{target}".equals(token)) {
                arguments.add(target);
            } else if ("{entry}".equals(token)) {
                arguments.add(entry);
            } else if (GuiCommand.isPrompt(token)) {
                final String answer = answerIndex < answers.size() ? answers.get(answerIndex++) : "";
                if (answer != null && !answer.trim().isEmpty()) {
                    arguments.add(GuiCommand.promptPrefix(token) + answer.trim());
                }
            } else {
                arguments.add(token);
            }
        }
        final StringBuilder builder = new StringBuilder(command.getCommand());
        for (final String argument : arguments) {
            if (argument != null && !argument.isEmpty()) {
                builder.append(' ').append(argument);
            }
        }
        if (ess.getSettings().isDebug()) {
            ess.getLogger().info("[Essence] GUI running command: " + builder.toString());
        }
        player.performCommand(builder.toString());
        closeMenuIfOpen(player);
    }

    /** Do not close an inventory opened by the command we just ran. */
    private void closeMenuIfOpen(final Player player) {
        final InventoryView view = player.getOpenInventory();
        if (view != null && view.getTopInventory() != null
                && view.getTopInventory().getHolder() instanceof MenuHolder) {
            player.closeInventory();
        }
    }

    /**
     * /warp refuses a warp the per-warp permission does not cover, so the screen
     * neither lists one nor teleports from a menu built while the node was held.
     *
     * <p>The node is spelled the way the store holds the warp, which is what the list shows and an operator
     * grants, even when a menu entry names the target in another case.</p>
     */
    private boolean warpPermitted(final User user, final String warp) {
        final String stored = ess.getWarps().canonicalName(warp);
        return WarpCategories.canUse(ess, user, stored == null ? warp : stored);
    }

    private boolean warpAllowed(final Player player, final String warp) {
        final User user = ess.getUser(player);
        if (warpPermitted(user, warp)) {
            return true;
        }
        if (user != null) {
            ess.showError(user.getSource(), new TranslatableException("warpUsePermission"), "warp");
        }
        return false;
    }

    /** The viewer's stored messages, oldest first, as {@code /mail clear <n>} counts them. */
    private static List<MailMessage> mailMessages(final User user) {
        if (user == null) {
            return Collections.emptyList();
        }
        final ArrayList<MailMessage> messages = user.getMailMessages();
        return messages == null ? Collections.<MailMessage>emptyList() : messages;
    }

    /** The 1-based position an inbox row names, or 0 when it names none. */
    private static int mailIndex(final String entry) {
        if (entry == null || !entry.startsWith(MAIL_MESSAGE_PREFIX)) {
            return 0;
        }
        try {
            return Integer.parseInt(entry.substring(MAIL_MESSAGE_PREFIX.length()));
        } catch (final NumberFormatException notAnIndex) {
            return 0;
        }
    }

    /** The digits of an inbox row, which are the position {@code /mail clear <n>} takes. */
    private static String mailPosition(final String entry) {
        final int index = mailIndex(entry);
        return index > 0 ? String.valueOf(index) : "";
    }

    /** The message at a 1-based position, or null when the inbox has no such row. */
    private static MailMessage mailMessage(final User user, final int index) {
        final List<MailMessage> messages = mailMessages(user);
        return index >= 1 && index <= messages.size() ? messages.get(index - 1) : null;
    }

    /** The opening of a message, short enough for a list row. */
    private static String mailRow(final MailMessage mail) {
        final String text = ChatColor.stripColor(colorize(mail.getMessage())).replace('\n', ' ').trim();
        return text.length() <= MAIL_ROW_CHARS ? text : text.substring(0, MAIL_ROW_CHARS) + "...";
    }

    /** The whole of a message, cut into lines an item's lore can hold. */
    private static String mailBody(final MailMessage mail) {
        final String text = ChatColor.stripColor(colorize(mail.getMessage())).replace('\r', ' ');
        final StringBuilder body = new StringBuilder();
        for (final String line : text.split("\n")) {
            String rest = line;
            while (rest.length() > MAIL_BODY_CHARS) {
                if (body.length() > 0) {
                    body.append('\n');
                }
                body.append(rest, 0, MAIL_BODY_CHARS);
                rest = rest.substring(MAIL_BODY_CHARS);
            }
            if (body.length() > 0) {
                body.append('\n');
            }
            body.append(rest);
        }
        return body.toString();
    }

    /** The ban record for a name, or null when the name is not banned. */
    private BanEntry banEntry(final String name) {
        for (final Object raw : ess.getServer().getBanList(BanList.Type.NAME).getBanEntries()) {
            final BanEntry ban = (BanEntry) raw;
            if (ban.getTarget().equalsIgnoreCase(name)) {
                return ban;
            }
        }
        return null;
    }

    /** The node /exp checks for one of its sub-commands. */
    private static String expNode(final String action) {
        return "show".equals(action) ? "essence.exp" : "essence.exp." + action;
    }

    /** The command a request entry runs for this click, or null when it has none. */
    private static String requestAction(final String entry, final ClickType click) {
        if (entry.startsWith("in:")) {
            return click == ClickType.RIGHT ? "tpdeny" : "tpaccept";
        }
        if (entry.startsWith("out:") && click != ClickType.RIGHT) {
            return "tpacancel";
        }
        return null;
    }

    /** The player name inside a request entry. */
    private static String requestName(final String entry) {
        final int colon = entry.indexOf(':');
        return colon < 0 || colon + 1 >= entry.length() ? null : entry.substring(colon + 1);
    }

    /**
     * /kit refuses a kit the per-kit permission does not cover, and /delkit
     * repeats the same check, so the screen neither lists one nor claims from a
     * menu built while the node was held.
     */
    private boolean kitPermitted(final User user, final String kit) {
        return user != null && user.isAuthorized("essence.kits." + kit);
    }

    private boolean kitAllowed(final Player player, final String kit) {
        final User user = ess.getUser(player);
        if (kitPermitted(user, kit)) {
            return true;
        }
        if (user != null) {
            ess.showError(user.getSource(), new TranslatableException("noKitPermission", "essence.kits." + kit), "kit");
        }
        return false;
    }

    /** Whether the kit action runs through a per-kit permission as well as its own node. */
    private static boolean kitNeedsNode(final String action) {
        return "claim".equals(action) || "delete".equals(action);
    }

    /**
     * A screen opens only for a player the commands behind it would accept. The
     * refusal is the command dispatch's own {@code noPerm} line, naming the node
     * the command checks, so a player who cannot run {@code /home} is told the
     * same thing whether they typed it or clicked the menu entry.
     */
    private boolean canOpen(final User user, final MenuHolder.Type type) {
        final String node = screenNode(type);
        if (node == null) {
            return true;
        }
        if (user != null && user.isAuthorized(node)) {
            return true;
        }
        if ((type == MenuHolder.Type.TICKETS || type == MenuHolder.Type.TICKET_DETAIL)
                && !ticketStatuses(user).isEmpty()) {
            return true;
        }
        if (user != null) {
            user.sendTl("noPerm", node);
        }
        return false;
    }

    /** The node a screen is gated on, or null when the screen lists no gated data. */
    private static String screenNode(final MenuHolder.Type type) {
        switch (type) {
            case HOMES:
            case HOME_DETAIL:
                return "essence.home";
            case WARPS:
            case WARP_DETAIL:
                return "essence.warp";
            case TELEPORT:
                return "essence.tpa";
            case EXP:
                return "essence.exp";
            case JAILS:
            case JAIL_DETAIL:
                return "essence.jails";
            case JAILED_PLAYERS:
                return "essence.jailedplayers";
            case WARNINGS:
            case WARNINGS_DETAIL:
                return "essence.warn";
            case MUTES:
                return "essence.mute";
            case BANS:
                return "essence.ban";
            case MAIL:
            case MAIL_DETAIL:
                return "essence.mail";
            case REQUESTS:
                return "essence.tpaccept";
            case ECONOMY_PLAYER:
                return "essence.eco";
            case KITS:
            case KIT_DETAIL:
                return "essence.kit";
            case WORLD_DETAIL:
                // /world settings is the command that writes what this page shows, so its node is the page's.
                return "essence.world.settings";
            case PERMISSIONS:
                // The page reads another player's access, so its own node gates it rather than a command's.
                return PERMISSIONS_NODE;
            case HOLOGRAMS:
            case HOLOGRAM_DETAIL:
                return "essence.hologram.admin";
            case NPCS:
            case NPC_DETAIL:
                return "essence.npc.admin";
            case KIT_SETTINGS:
            case KIT_SETTINGS_DETAIL:
                return "essence.createkit";
            case WARP_SETTINGS:
            case WARP_SETTINGS_DETAIL:
                return "essence.setwarp";
            case QUESTS:
                return "essence.quests";
            case TICKETS:
            case TICKET_DETAIL:
                return "essence.tickets.view";
            default:
                return null;
        }
    }

    /** The node a main-menu entry opens, or null while that screen is ungated. */
    private static String mainEntryNode(final String entry) {
        if ("homes".equals(entry)) {
            return "essence.home";
        }
        if ("warps".equals(entry)) {
            return "essence.warp";
        }
        if ("teleport".equals(entry)) {
            return "essence.tpa";
        }
        if ("kits".equals(entry)) {
            return "essence.kit";
        }
        if ("exp".equals(entry)) {
            return "essence.exp";
        }
        if ("mail".equals(entry)) {
            return "essence.mail";
        }
        if ("warnings".equals(entry)) {
            return "essence.warn";
        }
        if ("worlds".equals(entry)) {
            return "essence.world";
        }
        if ("quests".equals(entry)) {
            return "essence.quests";
        }
        if ("tickets".equals(entry)) {
            return "essence.tickets.view";
        }
        if ("staff".equals(entry)) {
            return "essence.anticheat.staff";
        }
        if ("modules".equals(entry)) {
            return "essence.config.config.yml";
        }
        if ("rewards".equals(entry)) {
            return "essence.config.config.yml";
        }
        if ("reports".equals(entry)) {
            return "essence.reports.list";
        }
        return null;
    }

    private boolean canUse(final User user, final GuiCommand command, final String target) {
        if (user == null) {
            return false;
        }
        final String required = GuiCommandRegistry.requiredPlugin(command);
        if (required != null && !ess.getServer().getPluginManager().isPluginEnabled(required)) {
            return false;
        }
        // A module that is switched off answers its commands with the dispatcher's disabled line, so a row that
        // would run one cannot work: the module registry is the same answer the dispatcher reads.
        if (!((Essence) ess).getModules().isCommandEnabled(baseName(command))) {
            return false;
        }
        final String stated = command.getPermissionNode();
        if (stated != null) {
            if (!statedGateAllows(user, stated)) {
                return false;
            }
            // The dispatcher still checks the command's own node before the narrowed one, so a row that names
            // a narrower node must not be offered to a viewer who holds it without the dispatch node.
            final String dispatchNode = commandNode(user, command);
            if (!dispatchNode.equals(stated) && this.definedPermissions.contains(dispatchNode)
                    && !user.isAuthorized(dispatchNode)) {
                return false;
            }
            // A player-page row states the sub-command's own node, and that command reads a second "others"
            // node for the player the page names: a holder of essence.exp.others alone was offered the exp
            // row and the click answered with the command's refusal. Only the player page names an account.
            final boolean namesAnotherAccount = target != null && !target.equalsIgnoreCase(user.getName());
            return !namesAnotherAccount || !"player".equals(command.getCategory())
                    || !this.definedPermissions.contains(stated + ".others")
                    || user.isAuthorized(stated + ".others");
        }
        final String base = baseName(command);
        if (!user.isAuthorized(commandNode(user, command))) {
            return false;
        }
        // A row with no target is the viewer's own command, so it is as much about them as one that names
        // them: the .others node belongs to the player page, whose target is somebody else. Asking for it
        // here hid /kit, /near and /afk from every player the command would have allowed.
        final boolean aboutTheViewer = target == null || target.equalsIgnoreCase(user.getName());
        if (!aboutTheViewer && definedPermissions.contains(PERMISSION_PREFIX + base + ".others")
                && !user.isAuthorized(PERMISSION_PREFIX + base + ".others")) {
            return false;
        }
        // /sudo refuses a second time, on the target: an exempt player is left untouched unless the sender may
        // bypass the exemption. The page offered the sudo rows anyway, so a staffer clicked into a refusal the
        // page already knew about.
        if (!aboutTheViewer && "sudo".equals(base) && this.sudoExempt(target)
                && !user.isAuthorized("essence.sudo.bypass")) {
            return false;
        }
        return true;
    }

    /**
     * Whether the viewer holds a row's stated node. The punishments row states the history family's base node and
     * {@code /punishments} admits a holder of any per-status slot of that family, so the row asks the same family
     * decision the command makes rather than the base node alone.
     */
    private static boolean statedGateAllows(final User user, final String stated) {
        if (PunishmentVisibility.VIEW_NODE.equals(stated)) {
            return PunishmentVisibility.mayView(user::isAuthorized);
        }
        return user.isAuthorized(stated);
    }

    /** True when the named player is online and holds the exemption {@code /sudo} stands down for. */
    private boolean sudoExempt(final String target) {
        final Player holder = target == null ? null : this.ess.getServer().getPlayerExact(target);
        if (holder == null) {
            return false;
        }
        final User other = this.ess.getUser(holder);
        return other != null && other.isAuthorized("essence.sudo.exempt");
    }

    /** The node the dispatcher checks for this entry's command, which is {@code essence.<command>}. */
    private static String commandNode(final User user, final GuiCommand command) {
        return user.getPermissionNode(baseName(command), PERMISSION_PREFIX);
    }

    /** The Bukkit command an entry runs, lower-cased, which is the dispatcher's authorization name. */
    private static String baseName(final GuiCommand command) {
        return command.getCommand().split(" ")[0].toLowerCase(Locale.ENGLISH);
    }

    /**
     * The node /home refuses this teleport on, or null when it would allow it.
     * Mirrors {@code Commandhome.goHome}: a home in another world needs the
     * {@code essence.worlds.<world>} node while {@code world-home-permissions} is on.
     */
    private String homeRefusalNode(final User user, final String home) {
        final Location location = user.getHome(home);
        if (location == null || location.getWorld() == null) {
            return null;
        }
        if (!ess.getSettings().isWorldHomePermissions() || user.getWorld() == location.getWorld()) {
            return null;
        }
        final String node = "essence.worlds." + location.getWorld().getName();
        return user.isAuthorized(node) ? null : node;
    }

    private List<String> getEntries(final Player player, final MenuHolder.Type type, final String target, final String category) {
        final User user = ess.getUser(player);
        switch (type) {
            case MAIN: {
                final List<String> entries = new ArrayList<>();
                for (final String entry : MAIN_ENTRIES) {
                    if ("tickets".equals(entry)) {
                        if (!ticketStatuses(user).isEmpty()) {
                            entries.add(entry);
                        }
                        continue;
                    }
                    if ("staff".equals(entry) && !((Essence) ess).getModules()
                            .isEnabled(dev.essence.core.modules.CoreModule.ANTICHEAT)) {
                        continue;
                    }
                    final String node = mainEntryNode(entry);
                    if (node == null || (user != null && user.isAuthorized(node))) {
                        entries.add(entry);
                    }
                }
                return entries;
            }
            case CATEGORIES: {
                final List<String> categories = new ArrayList<>();
                for (final String id : GuiCommandRegistry.CATEGORIES) {
                    for (final GuiCommand command : GuiCommandRegistry.forCategory(id)) {
                        if (canUse(user, command, null)) {
                            categories.add(id);
                            break;
                        }
                    }
                }
                return categories;
            }
            case COMMANDS: {
                final List<String> commands = new ArrayList<>();
                for (final GuiCommand command : GuiCommandRegistry.forCategory(category)) {
                    if (canUse(user, command, null)) {
                        commands.add(command.getId());
                    }
                }
                return commands;
            }
            case PLAYER_DETAIL: {
                final List<String> actions = new ArrayList<>();
                for (final String id : PLAYER_ACTION_IDS) {
                    final GuiCommand action = GuiCommandRegistry.get("player:" + id);
                    if (action != null && canUse(user, action, target)) {
                        actions.add(id);
                    }
                }
                if (user != null && user.isAuthorized(PERMISSIONS_NODE)) {
                    actions.add(PERMISSIONS_ENTRY);
                }
                return actions;
            }
            case PERMISSIONS: {
                final List<String> nodes = this.heldEssenceNodes(target);
                if (nodes.isEmpty()) {
                    // Nothing held and nothing readable are different answers: an offline account has no Player,
                    // and an empty page would read as "holds nothing".
                    return this.permissionsHolder(target) == null
                            ? Collections.singletonList(PERMISSIONS_OFFLINE_ENTRY) : nodes;
                }
                return nodes;
            }
            case WARNINGS_DETAIL: {
                final List<String> entries = new ArrayList<>();
                final List<Warnings.Warning> warnings = ess.getWarnings().get(target);
                for (int i = 0; i < warnings.size(); i++) {
                    entries.add("w" + i);
                }
                for (final GuiCommand action : GuiCommandRegistry.forScreen("warnings-detail")) {
                    if (canUse(user, action, target)) {
                        entries.add(action.getId());
                    }
                }
                return entries;
            }
            case BANS: {
                final List<String> names = new ArrayList<>();
                for (final Object raw : ess.getServer().getBanList(BanList.Type.NAME).getBanEntries()) {
                    final BanEntry ban = (BanEntry) raw;
                    names.add(ban.getTarget());
                }
                Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                return names;
            }
            case MAIL: {
                final List<String> entries = new ArrayList<>();
                for (int index = 0; index < mailMessages(user).size(); index++) {
                    entries.add(MAIL_MESSAGE_PREFIX + (index + 1));
                }
                return entries;
            }
            case MAIL_DETAIL: {
                final List<String> entries = new ArrayList<>();
                if (mailIndex(target) > 0) {
                    entries.add(MAIL_CARD);
                }
                for (final GuiCommand action : GuiCommandRegistry.forScreen("mail-detail")) {
                    if (canUse(user, action, null)) {
                        entries.add(action.getId());
                    }
                }
                return entries;
            }
            case MUTES: {
                final List<String> names = new ArrayList<>();
                for (final UUID uuid : ess.getUsers().getAllUserUUIDs()) {
                    final User muted = ess.getUser(uuid);
                    if (muted != null && muted.isMuted()) {
                        names.add(muted.getName());
                    }
                }
                Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                return names;
            }
            case WARNINGS: {
                final List<String> names = new ArrayList<>(ess.getWarnings().getPlayers());
                Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                return names;
            }
            case HOMES: {
                if (user == null) {
                    return Collections.<String>emptyList();
                }
                final List<String> homes = new ArrayList<>();
                for (final String home : user.getHomes()) {
                    if (homeRefusalNode(user, home) == null) {
                        homes.add(home);
                    }
                }
                return homes;
            }
            case HOME_DETAIL: {
                final List<String> actions = new ArrayList<>();
                for (final GuiCommand action : GuiCommandRegistry.forScreen("home-detail")) {
                    if (canUse(user, action, target)) {
                        actions.add(action.getId());
                    }
                }
                return actions;
            }
            case WARPS: {
                final List<String> warps = new ArrayList<>();
                for (final String warp : ess.getWarps().getList()) {
                    if (warpPermitted(user, warp)) {
                        warps.add(warp);
                    }
                }
                return warps;
            }
            case WARP_DETAIL: {
                final List<String> actions = new ArrayList<>();
                for (final GuiCommand action : GuiCommandRegistry.forScreen("warp-detail")) {
                    if (canUse(user, action, target) && (!"teleport".equals(action.getId()) || warpPermitted(user, target))) {
                        actions.add(action.getId());
                    }
                }
                return actions;
            }
            case JAILS: {
                final List<String> jails = new ArrayList<>();
                try {
                    jails.addAll(ess.getJails().getList());
                } catch (final Exception ex) {
                    return jails;
                }
                Collections.sort(jails, String.CASE_INSENSITIVE_ORDER);
                return jails;
            }
            case JAIL_DETAIL: {
                final List<String> actions = new ArrayList<>();
                for (final GuiCommand action : GuiCommandRegistry.forScreen("jail-detail")) {
                    if (canUse(user, action, target)) {
                        actions.add(action.getId());
                    }
                }
                return actions;
            }
            case SETTINGS: {
                final List<String> actions = new ArrayList<>();
                final String scope = player.getName().equalsIgnoreCase(target) ? null : target;
                for (final GuiCommand action : GuiCommandRegistry.forScreen("settings")) {
                    if (canUse(user, action, scope)) {
                        actions.add(action.getId());
                    }
                }
                return actions;
            }
            case JAILED_PLAYERS: {
                final List<String> names = new ArrayList<>();
                for (final Player jailed : ess.getJailedPlayers()) {
                    names.add(jailed.getName());
                }
                Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                return names;
            }
            case EXP: {
                final List<String> actions = new ArrayList<>();
                final String scope = player.getName().equalsIgnoreCase(target) ? null : target;
                for (final GuiCommand action : GuiCommandRegistry.forScreen("exp")) {
                    if (canUse(user, action, scope)) {
                        actions.add(action.getId());
                    }
                }
                return actions;
            }
            case REQUESTS: {
                final List<String> requests = new ArrayList<>();
                if (user != null) {
                    for (final String requester : user.getPendingTpaKeys()) {
                        requests.add("in:" + requester);
                    }
                    if (user.isAuthorized("essence.tpacancel")) {
                        for (final Player online : Bukkit.getOnlinePlayers()) {
                            final User other = ess.getUser(online);
                            if (other != null && !other.equals(user)
                                    && (other.hasOutstandingTpaRequest(user.getName(), false)
                                    || other.hasOutstandingTpaRequest(user.getName(), true))) {
                                requests.add("out:" + online.getName());
                            }
                        }
                    }
                }
                Collections.sort(requests, String.CASE_INSENSITIVE_ORDER);
                return requests;
            }
            case KITS: {
                final List<String> kits = new ArrayList<>(ess.getKits().getKitKeys());
                Collections.sort(kits, String.CASE_INSENSITIVE_ORDER);
                final List<String> visible = new ArrayList<>();
                for (final String kit : kits) {
                    if (kitPermitted(user, kit)) {
                        visible.add(kit);
                    }
                }
                return visible;
            }
            case KIT_DETAIL: {
                final List<String> actions = new ArrayList<>();
                for (final GuiCommand action : GuiCommandRegistry.forScreen("kit-detail")) {
                    if (canUse(user, action, target) && (!kitNeedsNode(action.getId()) || kitPermitted(user, target))) {
                        actions.add(action.getId());
                    }
                }
                return actions;
            }
            case PLAYERS:
                return playerEntries(player);
            case SEARCH:
                return searchEntries(player, target);
            case TELEPORT: {
                final List<String> names = new ArrayList<>();
                for (final Player online : Bukkit.getOnlinePlayers()) {
                    if (isVisible(player, online)) {
                        names.add(online.getName());
                    }
                }
                Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                return names;
            }
            case CONFIG: {
                final List<String> entries = new ArrayList<>();
                entries.add("all");
                entries.addAll(ess.getConfigReload().ids());
                return entries;
            }
            case CONFIG_FILES:
                return ess.getConfigEditor().ids();
            case CONFIG_KEYS: {
                final ConfigDocument document = this.documents.get(player.getUniqueId());
                return document == null ? Collections.<String>emptyList() : document.paths();
            }
            case CONFIG_LIVE:
                return target == null ? Collections.<String>emptyList() : this.configBrowser.keys(target);
            case QUESTS: {
                final List<String> ids = new ArrayList<>();
                for (final Quest quest : ess.getQuests().all()) {
                    ids.add(quest.getId());
                }
                return ids;
            }
            case MODULES: {
                final List<String> ids = new ArrayList<>();
                for (final FeatureModule module : ess.getModules().modules()) {
                    ids.add(module.id());
                }
                return ids;
            }
            case MODULE_SETTINGS:
                return ModuleSettings.keys(this.configBrowser, target);
            case REWARDS:
                return REWARD_SETTINGS;
            case REPORTS: {
                final List<String> ids = new ArrayList<>();
                for (final Reports.Report report : ess.getReports().visible(reportStatuses(user))) {
                    ids.add(String.valueOf(report.getId()));
                }
                return ids;
            }
            case TICKETS: {
                final List<String> ids = new ArrayList<>();
                for (final Tickets.Ticket ticket : ess.getTickets().visible(ticketStatuses(user))) {
                    ids.add(String.valueOf(ticket.getId()));
                }
                return ids;
            }
            case TICKET_DETAIL: {
                final List<String> entries = new ArrayList<>();
                final Tickets.Ticket ticket = target == null ? null : ess.getTickets().get(ticketId(target));
                if (ticket != null && ticket.getStatus().isWaiting()
                        && ticketStatuses(user).contains(ticket.getStatus())) {
                    entries.add("claim");
                    entries.add("close");
                }
                return entries;
            }
            case HOLOGRAMS: {
                final List<String> entries = new ArrayList<>();
                entries.add(MODULE_CREATE_ENTRY);
                entries.add(MODULE_SETTINGS_ENTRY);
                entries.addAll(ess.getHolograms().all().keySet());
                return entries;
            }
            case HOLOGRAM_DETAIL: {
                final List<String> entries = new ArrayList<>();
                final Hologram hologram = target == null ? null : ess.getHolograms().get(target);
                if (hologram != null) {
                    for (int index = 0; index < hologram.getLines().size(); index++) {
                        entries.add(HOLOGRAM_LINE_PREFIX + index);
                    }
                    entries.addAll(HOLOGRAM_ACTIONS);
                }
                return entries;
            }
            case NPCS: {
                final List<String> entries = new ArrayList<>();
                entries.add(MODULE_CREATE_ENTRY);
                entries.add(MODULE_SETTINGS_ENTRY);
                entries.addAll(ess.getNpcs().all().keySet());
                return entries;
            }
            case NPC_DETAIL: {
                final List<String> entries = new ArrayList<>();
                if (target != null && ess.getNpcs().get(target) != null) {
                    entries.addAll(NPC_ACTIONS);
                }
                return entries;
            }
            case KIT_SETTINGS: {
                final List<String> entries = new ArrayList<>();
                entries.add(MODULE_CREATE_ENTRY);
                entries.add(MODULE_SETTINGS_ENTRY);
                final List<String> kits = new ArrayList<>(ess.getKits().getKitKeys());
                Collections.sort(kits, String.CASE_INSENSITIVE_ORDER);
                entries.addAll(kits);
                return entries;
            }
            case KIT_SETTINGS_DETAIL: {
                final List<String> entries = new ArrayList<>();
                if (target != null && ess.getKits().matchKit(target) != null) {
                    for (int index = 0; index < ess.getKits().kitItems(target).size(); index++) {
                        entries.add(KIT_ITEM_PREFIX + index);
                    }
                    entries.addAll(KIT_SETTINGS_ACTIONS);
                }
                return entries;
            }
            case WARP_SETTINGS: {
                final List<String> entries = new ArrayList<>();
                entries.add(MODULE_CREATE_ENTRY);
                entries.add(MODULE_SETTINGS_ENTRY);
                entries.addAll(ess.getWarps().getList());
                return entries;
            }
            case WARP_SETTINGS_DETAIL: {
                final List<String> entries = new ArrayList<>();
                if (target != null && ess.getWarps().isWarp(target)) {
                    entries.addAll(WARP_SETTINGS_ACTIONS);
                }
                return entries;
            }
            case CONFIG_LIST: {
                final ConfigDocument document = this.documents.get(player.getUniqueId());
                return document == null ? Collections.<String>emptyList() : document.entries(category);
            }
            case ECONOMY_PLAYER: {
                // The card leads the list only when an action follows it: a page that may do
                // nothing must not still show what the account holds.
                final List<String> entries = new ArrayList<>();
                for (final GuiCommand action : GuiCommandRegistry.forScreen(ECONOMY_SCREEN)) {
                    if (canUse(user, action, target)) {
                        if (entries.isEmpty()) {
                            entries.add(BALANCE_ENTRY);
                        }
                        entries.add(action.getId());
                    }
                }
                return entries;
            }
            case WORLDS:
                // The same union /world list shows: what the server has loaded and what the file records.
                return this.worldNames();
            case WORLD_DETAIL: {
                final List<String> entries = new ArrayList<>(WORLD_SETTING_IDS);
                if (user != null && user.isAuthorized("essence.world.delete")) {
                    entries.add(WORLD_DELETE_ENTRY);
                }
                return entries;
            }
            case MODERATION:
                return commandEntries(user, GuiCommandRegistry.MODERATION);
            default:
                return Collections.emptyList();
        }
    }

    /** A category's entries, minus the commands the viewer would be refused. */
    private List<String> commandEntries(final User user, final String category) {
        final List<String> commands = new ArrayList<>();
        for (final GuiCommand command : GuiCommandRegistry.forCategory(category)) {
            if (canUse(user, command, null)) {
                commands.add(command.getId());
            }
        }
        return commands;
    }

    /** The players this viewer may see, which is what the picker offers. */
    private List<String> playerEntries(final Player player) {
        final List<String> names = new ArrayList<>();
        for (final Player online : Bukkit.getOnlinePlayers()) {
            if (isVisible(player, online)) {
                names.add(online.getName());
            }
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /**
     * The account a page is about, read the way /eco reads its target: the online player when there
     * is one, otherwise the stored user. Never cached here, so a balance is the balance at render.
     */
    private User economyTarget(final String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        try {
            return ess.matchUser(ess.getServer(), null, name, true, true);
        } catch (final PlayerNotFoundException ex) {
            return null;
        }
    }

    private void render(final MenuHolder holder, final Player player) {
        final Inventory inventory = holder.getInventory();
        final ItemStack filler = item("filler", " ", null);
        for (int i = 0; i < inventory.getSize(); i++) {
            inventory.setItem(i, filler);
        }
        final int start = holder.getPage() * MenuHolder.PAGE_SIZE;
        final List<String> entries = holder.getEntries();
        for (int i = 0; i < MenuHolder.PAGE_SIZE && start + i < entries.size(); i++) {
            final String entry = entries.get(start + i);
            inventory.setItem(i, entryItem(holder, player, entry));
        }
        if (holder.getPage() > 0) {
            inventory.setItem(MenuHolder.SLOT_PREVIOUS, item("previous",
                    this.label(player, "nav", "previous", "&f&l« Previous"), null));
        }
        if ((holder.getPage() + 1) * MenuHolder.PAGE_SIZE < entries.size()) {
            inventory.setItem(MenuHolder.SLOT_NEXT, item("next",
                    this.label(player, "nav", "next", "&f&lNext »"), null));
        }
        if (holder.getType() == MenuHolder.Type.COMMANDS && GuiCommandRegistry.MODERATION.equals(holder.getCategory())) {
            final User tabUser = ess.getUser(player);
            if (tabUser != null && tabUser.isAuthorized("essence.jails")) {
                inventory.setItem(MenuHolder.SLOT_ACTION, item("action-moderation-jails",
                        colorize("&a&l" + colorizeFor(player, message(player, "action-moderation-jails"))),
                        colorizeFor(player, message(player, "moderation-jails-hint"))));
            }
            if (tabUser != null && tabUser.isAuthorized("essence.jailedplayers")) {
                inventory.setItem(MenuHolder.SLOT_ACTION_2, item("action-moderation-jailed",
                        colorize("&c&l" + colorizeFor(player, message(player, "action-moderation-jailed"))),
                        colorizeFor(player, message(player, "moderation-jailed-hint"))));
            }
            if (tabUser != null && tabUser.isAuthorized("essence.warn")) {
                inventory.setItem(MenuHolder.SLOT_ACTION_3, item("action-moderation-warnings",
                        colorize("&e&l" + colorizeFor(player, message(player, "action-moderation-warnings"))),
                        colorizeFor(player, message(player, "moderation-warnings-hint"))));
            }
            if (tabUser != null && tabUser.isAuthorized("essence.ban")) {
                inventory.setItem(MenuHolder.SLOT_ACTION_5, item("action-moderation-bans",
                        colorize("&4&l" + colorizeFor(player, message(player, "action-moderation-bans"))),
                        colorizeFor(player, message(player, "moderation-bans-hint"))));
            }
            if (tabUser != null && tabUser.isAuthorized("essence.mute")) {
                inventory.setItem(MenuHolder.SLOT_ACTION_4, item("action-moderation-mutes",
                        colorize("&8&l" + colorizeFor(player, message(player, "action-moderation-mutes"))),
                        colorizeFor(player, message(player, "moderation-mutes-hint"))));
            }
        }
        if (holder.getType() == MenuHolder.Type.TELEPORT) {
            final User user = ess.getUser(player);
            if (user != null && user.isAuthorized("essence.tpaccept")) {
                inventory.setItem(MenuHolder.SLOT_ACTION, item("action-teleport-requests",
                        colorize("&a&l" + colorizeFor(player, message(player, "action-teleport-requests"))),
                        colorizeFor(player, message(player, "teleport-requests-hint"))));
            }
        }
        if (holder.getType() == MenuHolder.Type.KITS) {
            final GuiCommand create = GuiCommandRegistry.get("kit-screen:create");
            if (create != null && canUse(ess.getUser(player), create, null)) {
                inventory.setItem(MenuHolder.SLOT_ACTION, item("action-kit-screen-create",
                        colorize("&a&l" + colorizeFor(player, message(player, "action-kit-screen-create"))),
                        colorizeFor(player, message(player, "kit-create-hint"))));
            }
        }
        if (holder.getType() == MenuHolder.Type.PLAYERS) {
            if (PURPOSE_ECONOMY.equals(holder.getCategory())) {
                inventory.setItem(MenuHolder.SLOT_ACTION, item("economy-commands",
                        this.label(player, "button", "economy-commands", "&6&lEconomy Commands"),
                        colorizeFor(player, message(player, "economy-commands-hint"))));
            } else {
                inventory.setItem(MenuHolder.SLOT_ACTION, item("players-search",
                        this.label(player, "button", "search", "&b&lSearch"),
                        colorizeFor(player, message(player, "search-open-hint"))));
            }
        }
        if (holder.getType() == MenuHolder.Type.SEARCH) {
            inventory.setItem(MenuHolder.SLOT_ACTION, item("players-search",
                    this.label(player, "button", "search-again", "&b&lSearch Again"),
                    colorizeFor(player, message(player, "search-again-hint"))));
        }
        if (holder.getType() == MenuHolder.Type.WORLDS) {
            final User worldUser = ess.getUser(player);
            if (worldUser != null && worldUser.isAuthorized("essence.world.create")) {
                inventory.setItem(MenuHolder.SLOT_ACTION, item("action-world-create",
                        colorize("&a&l" + colorizeFor(player, message(player, "action-world-create"))),
                        colorizeFor(player, message(player, "world-create-hint"))));
            }
        }
        if (holder.getType() == MenuHolder.Type.PERMISSIONS) {
            if (!this.permissionEditor.isAvailable()) {
                inventory.setItem(MenuHolder.SLOT_ACTION_2, item("permission-view-only",
                        colorize("&7&l" + colorizeFor(player, message(player, "permission-view-only-title"))),
                        colorizeFor(player, message(player, "permission-view-only-no-plugin"))));
            } else if (this.mayEditPermissions(player)) {
                inventory.setItem(MenuHolder.SLOT_ACTION, item("action-permission-grant",
                        colorize("&a&l" + colorizeFor(player, message(player, "action-permission-grant"))),
                        colorizeFor(player, message(player, "permission-grant-hint"))
                                .replace("{player}", holder.getTarget() == null ? "" : holder.getTarget())));
            } else {
                inventory.setItem(MenuHolder.SLOT_ACTION_2, item("permission-view-only",
                        colorize("&7&l" + colorizeFor(player, message(player, "permission-view-only-title"))),
                        colorizeFor(player, message(player, "permission-view-only-hint"))));
            }
        }
        inventory.setItem(MenuHolder.SLOT_BACK, item("back", this.label(player, "nav", "back", "&c&lBack"), null));
        inventory.setItem(MenuHolder.SLOT_CLOSE, item("close", this.label(player, "nav", "close", "&7&lClose"), null));
        if (holder.getType() == MenuHolder.Type.CONFIG_LIST) {
            inventory.setItem(SLOT_ADD_ENTRY,
                    item("config-add", this.label(player, "button", "config-add-entry", "&a&l+ Add entry"), null));
        }
    }

    private ItemStack entryItem(final MenuHolder holder, final Player player, final String entry) {
        final MenuHolder.Type type = holder.getType();
        final String display;
        final String lore;
        final String itemKey;
        switch (type) {
            case MAIN:
                display = this.label(player, "main", entry, "&6&l" + titleCase(entry));
                lore = colorizeFor(player, message(player, "menu-" + entry));
                itemKey = "main-" + entry;
                break;
            case CATEGORIES:
                display = this.label(player, "category", entry, "&6&l" + titleCase(entry));
                lore = colorizeFor(player, message(player, "category-" + entry));
                itemKey = "category-" + entry;
                break;
            case COMMANDS:
            case MODERATION: {
                final GuiCommand command = GuiCommandRegistry.get(entry);
                if (command == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = colorize("&e&l/" + command.getId());
                lore = commandLore(player, command);
                itemKey = "cmd-" + command.getId();
                break;
            }
            case PLAYER_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("player:" + entry);
                if (action == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = this.label(player, "action", entry, "&c&l" + titleCase(entry));
                lore = colorizeFor(player, message(player, "action-hint").replace("{player}", holder.getTarget())
                        .replace("{command}", "/" + action.getCommand()));
                itemKey = "action-" + entry;
                break;
            }
            case WARNINGS_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("warnings-detail:" + entry);
                if (action != null) {
                    display = colorize("&e&l" + colorizeFor(player, message(player, "action-warnings-detail-" + entry)));
                    lore = commandLore(player, action, holder.getTarget());
                    itemKey = "action-warnings-detail-" + entry;
                    break;
                }
                final List<Warnings.Warning> warnings = ess.getWarnings().get(holder.getTarget());
                final int index = Integer.parseInt(entry.substring(1));
                if (index < 0 || index >= warnings.size()) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                final Warnings.Warning warning = warnings.get(index);
                display = colorize("&c&l" + warning.getReason());
                lore = colorizeFor(player, message(player, "warning-hint")
                        .replace("{issuer}", warning.getIssuer())
                        .replace("{date}", DATE_FORMAT.format(Instant.ofEpochMilli(warning.getTime()))));
                itemKey = "warn";
                break;
            }
            case BANS: {
                final BanEntry ban = banEntry(entry);
                display = colorize("&4&l" + entry);
                lore = ban == null ? colorizeFor(player, message(player, "ban-hint"))
                        : colorizeFor(player, message(player, "ban-detail-hint")
                                .replace("{issuer}", String.valueOf(ban.getSource()))
                                .replace("{reason}", String.valueOf(ban.getReason()))
                                .replace("{expires}", ban.getExpiration() == null
                                        ? message(player, "ban-permanent") : DATE_FORMAT.format(ban.getExpiration().toInstant())));
                itemKey = "player";
                break;
            }
            case MAIL: {
                final MailMessage mail = mailMessage(ess.getUser(player), mailIndex(entry));
                if (mail == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = colorize("&" + (mail.isRead() ? "7&l" : "e&l") + mailRow(mail));
                lore = colorizeFor(player, message(player, mail.isRead() ? "mail-read-hint" : "mail-unread-hint"))
                        .replace("{sender}", String.valueOf(mail.getSenderUsername()))
                        .replace("{date}", DATE_FORMAT.format(Instant.ofEpochMilli(mail.getTimeSent())))
                        + colorizeFor(player, mail.isExpired() ? "\n" + message(player, "mail-expired") : "");
                itemKey = mail.isRead() ? "mail" : "mail-unread";
                break;
            }
            case MAIL_DETAIL: {
                if (MAIL_CARD.equals(entry)) {
                    final MailMessage mail = mailMessage(ess.getUser(player), mailIndex(holder.getTarget()));
                    if (mail == null) {
                        return item("fallback", colorize("&e" + entry), null);
                    }
                    display = colorize("&e&l" + colorizeFor(player, message(player, "mail-card")));
                    lore = colorizeFor(player, message(player, "mail-card-hint")
                            .replace("{sender}", String.valueOf(mail.getSenderUsername()))
                            .replace("{date}", DATE_FORMAT.format(Instant.ofEpochMilli(mail.getTimeSent()))))
                            + "\n" + colorizeFor(player, mailBody(mail));
                    itemKey = "mail";
                    break;
                }
                final GuiCommand action = GuiCommandRegistry.get("mail-detail:" + entry);
                if (action == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = colorize("&e&l" + colorizeFor(player, message(player, "action-mail-" + entry)));
                lore = commandLore(player, action).replace("{entry}", mailPosition(holder.getTarget()));
                itemKey = "action-mail-" + entry;
                break;
            }
            case MUTES:
                display = colorize("&8&l" + entry);
                lore = colorizeFor(player, message(player, "mute-hint"));
                itemKey = "player";
                break;
            case WARNINGS: {
                final int count = ess.getWarnings().get(entry).size();
                display = colorize("&b" + entry);
                lore = colorizeFor(player, message(player, "warnings-hint").replace("{count}", String.valueOf(count)));
                itemKey = "player";
                break;
            }
            case HOMES:
                display = colorize("&e&l" + entry);
                lore = colorizeFor(player, message(player, "teleport-hint"));
                itemKey = "home";
                break;
            case HOME_DETAIL:
            case WARP_DETAIL: {
                final String screen = type == MenuHolder.Type.HOME_DETAIL ? "home-detail" : "warp-detail";
                final GuiCommand action = GuiCommandRegistry.get(screen + ":" + entry);
                if (action == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = colorize("&e&l" + colorizeFor(player, message(player, "action-" + screen + "-" + entry)));
                lore = commandLore(player, action, holder.getTarget());
                itemKey = "action-" + screen + "-" + entry;
                break;
            }
            case WARPS:
                display = colorize("&e&l" + entry);
                lore = colorizeFor(player, message(player, "warp-hint"));
                itemKey = "warp";
                break;
            case KITS:
                display = colorize("&e&l" + entry);
                lore = kitHint(player, entry);
                itemKey = "kit";
                break;
            case KIT_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("kit-detail:" + entry);
                if (action == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = colorize("&e&l" + colorizeFor(player, message(player, "action-kit-detail-" + entry)));
                lore = commandLore(player, action, holder.getTarget());
                itemKey = "action-kit-detail-" + entry;
                break;
            }
            case JAILS:
                display = colorize("&e&l" + entry);
                lore = colorizeFor(player, message(player, "jail-hint"));
                itemKey = "warp";
                break;
            case JAIL_DETAIL: {
                final GuiCommand action = GuiCommandRegistry.get("jail-detail:" + entry);
                if (action == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = colorize("&e&l" + colorizeFor(player, message(player, "action-jail-detail-" + entry)));
                lore = commandLore(player, action, holder.getTarget());
                itemKey = "action-jail-detail-" + entry;
                break;
            }
            case JAILED_PLAYERS:
                display = colorize("&c&l" + entry);
                lore = colorizeFor(player, message(player, "jailed-hint"));
                itemKey = "player";
                break;
            case WORLDS:
                display = colorize("&e&l" + entry);
                lore = this.worldLore(player, entry);
                itemKey = "world";
                break;
            case WORLD_DETAIL:
                display = colorize("&e&l" + colorizeFor(player, message(player, "action-world-" + entry)));
                lore = this.worldSettingLore(player, holder.getTarget(), entry);
                itemKey = "action-world-" + entry;
                break;
            case PERMISSIONS: {
                if (PERMISSIONS_OFFLINE_ENTRY.equals(entry)) {
                    display = colorize("&c&l" + colorizeFor(player, message(player, "permissions-offline-title")));
                    lore = colorizeFor(player, message(player, "permissions-offline-hint"))
                            .replace("{player}", holder.getTarget() == null ? "" : holder.getTarget());
                    itemKey = "permissions-offline";
                    break;
                }
                display = colorize("&e" + entry);
                lore = this.permissionLore(player, holder.getTarget(), entry);
                itemKey = "permission";
                break;
            }
            case SETTINGS: {
                final GuiCommand action = GuiCommandRegistry.get("settings:" + entry);
                if (action == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = colorize("&e&l" + colorizeFor(player, message(player, "action-settings-" + entry)));
                lore = commandLore(player, action, holder.getTarget());
                itemKey = "action-settings-" + entry;
                break;
            }
            case TELEPORT:
                display = colorize("&b" + entry);
                lore = colorizeFor(player, message(player, "tpa-hint"));
                itemKey = "player";
                break;
            case ECONOMY_PLAYER: {
                if (BALANCE_ENTRY.equals(entry)) {
                    display = colorize("&6&l" + holder.getTarget());
                    lore = economyCardLore(player, holder.getTarget(), economyTarget(holder.getTarget()));
                    itemKey = "economy-balance";
                    break;
                }
                final GuiCommand action = GuiCommandRegistry.get(ECONOMY_SCREEN + ":" + entry);
                if (action == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = this.label(player, "economy", entry, "&a&l" + titleCase(entry));
                lore = colorizeFor(player, message(player, "economy-" + entry + "-hint")
                        .replace("{player}", holder.getTarget() == null ? "" : holder.getTarget()));
                itemKey = "economy-" + entry;
                break;
            }
            case SEARCH:
                display = colorize("&b" + entryName(entry));
                lore = colorizeFor(player, message(player, entry.startsWith(OFFLINE_PREFIX)
                        ? "search-offline-hint" : "info-hint"));
                itemKey = entry.startsWith(OFFLINE_PREFIX) ? "search-offline" : "player";
                break;
            case PLAYERS:
                display = colorize("&b" + entry);
                lore = colorizeFor(player, message(player, PURPOSE_ECONOMY.equals(holder.getCategory())
                        ? "economy-picker-hint" : "info-hint"));
                itemKey = "player";
                break;
            case EXP: {
                final GuiCommand action = GuiCommandRegistry.get("exp:" + entry);
                if (action == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                display = colorize("&e&l" + colorizeFor(player, message(player, "action-exp-" + entry)));
                lore = commandLore(player, action, holder.getTarget());
                itemKey = "action-exp-" + entry;
                break;
            }
            case REQUESTS: {
                final String name = requestName(entry);
                display = colorize("&b&l" + (name == null ? entry : name));
                final String key = entry.startsWith("in:") ? "request-in-hint" : "request-out-hint";
                lore = colorizeFor(player, message(player, key));
                itemKey = "player";
                break;
            }
            case CONFIG: {
                display = colorize("&b&l" + entry);
                final String hint = colorizeFor(player,
                        message(player, "all".equalsIgnoreCase(entry) ? "config-all-hint" : "config-hint"));
                lore = "all".equalsIgnoreCase(entry) ? hint : hint + "\n" + this.configStateLore(player, entry);
                itemKey = "all".equalsIgnoreCase(entry) ? "config-all" : "config";
                break;
            }
            case CONFIG_FILES:
                display = colorize("&b&l" + entry);
                lore = colorizeFor(player, message(player, "config-edit-hint")) + "\n"
                        + colorizeFor(player, message(player, "config-read-hint"));
                itemKey = "config";
                break;
            case CONFIG_LIVE: {
                final String file = holder.getTarget();
                display = colorize("&e" + entry);
                lore = colorizeFor(player, message(player, "config-live-value")
                        .replace("{value}", this.condensed(this.configBrowser.value(file, entry))))
                        + "\n" + colorizeFor(player, message(player, "config-live-type")
                        .replace("{type}", this.configBrowser.type(file, entry)));
                itemKey = "config";
                break;
            }
            case CONFIG_KEYS: {
                final ConfigDocument document = this.documents.get(player.getUniqueId());
                final boolean list = document != null && document.isList(entry);
                display = colorize("&e" + entry);
                lore = colorizeFor(player, message(player, list ? "config-list-hint" : "config-key-hint")
                        .replace("{value}", document == null ? "" : document.value(entry)));
                itemKey = list ? "config-all" : "config";
                break;
            }
            case CONFIG_LIST:
                display = colorize("&e" + entry);
                lore = colorizeFor(player, message(player, "config-entry-hint"));
                itemKey = "config";
                break;
            case QUESTS: {
                final Quest quest = ess.getQuests().get(entry);
                if (quest == null) {
                    return item("fallback", colorize("&e" + entry), null);
                }
                final boolean done = ess.getQuests().isCompleted(player.getUniqueId(), quest.getId());
                display = colorize((done ? "&a&l" : "&e&l") + quest.getName());
                final StringBuilder questLore = new StringBuilder();
                if (!quest.getDescription().isEmpty()) {
                    questLore.append(colorizeFor(player, quest.getDescription()));
                }
                final String line = done ? message(player, "quest-done")
                        : message(player, "quest-progress")
                                .replace("{progress}", String.valueOf(ess.getQuests().progress(player.getUniqueId(), quest)))
                                .replace("{target}", String.valueOf(quest.getAmount()));
                if (questLore.length() > 0) {
                    questLore.append('\n');
                }
                questLore.append(colorizeFor(player, line));
                lore = questLore.toString();
                itemKey = quest.getKind() == Quest.Kind.QUEST ? "quest" : "achievement";
                break;
            }
            case MODULES: {
                final boolean enabled = ess.getModules().isEnabled(entry);
                final String base = colorizeFor(player,
                        message(player, enabled ? "module-enabled-hint" : "module-disabled-hint"));
                display = colorize((enabled ? "&a&l" : "&c&l") + entry);
                final boolean settings = "holograms".equals(entry) || "npcs".equals(entry)
                        || "kits".equals(entry) || "warps".equals(entry) || ModuleSettings.file(entry) != null;
                lore = settings ? base + "\n" + colorizeFor(player, message(player, "module-settings-hint")) : base;
                itemKey = enabled ? "module-on" : "module-off";
                break;
            }
            case MODULE_SETTINGS: {
                final String file = ModuleSettings.file(holder.getTarget());
                display = colorize("&e" + entry);
                lore = colorizeFor(player, message(player, "module-setting-hint")
                        .replace("{value}", this.condensed(
                                ModuleSettings.displayValue(this.configBrowser, holder.getTarget(), entry))));
                itemKey = "module-setting";
                break;
            }
            case REWARDS: {
                display = colorize("&e" + entry);
                lore = colorizeFor(player, message(player, "reward-setting-hint")
                        .replace("{value}", this.configValue(entry)));
                itemKey = "reward-setting";
                break;
            }
            case TICKETS: {
                final Tickets.Ticket ticket = ess.getTickets().get(ticketId(entry));
                display = ticket == null ? colorize("&e" + entry)
                        : colorize("&e&l#" + ticket.getId() + " &7" + ticket.getCreatorName());
                lore = ticket == null ? null : colorizeFor(player, message(player, "ticket-entry-hint")
                        .replace("{status}", ticket.getStatus().id())
                        .replace("{message}", ticket.getMessage())
                        .replace("{handler}", ticket.getHandler().isEmpty() ? "-" : ticket.getHandler()));
                itemKey = "ticket";
                break;
            }
            case TICKET_DETAIL: {
                display = colorize("&e" + entry);
                lore = colorizeFor(player, message(player, "ticket-" + entry + "-hint"));
                itemKey = "ticket";
                break;
            }
            case REPORTS: {
                final Reports.Report report = ess.getReports().get(reportId(entry));
                if (report == null) {
                    return item("fallback", colorize("&e#" + entry), null);
                }
                display = colorize("&e&l#" + report.getId() + " &7" + report.getTargetName());
                lore = colorizeFor(player, message(player, "report-hint")
                        .replace("{reporter}", report.getReporterName())
                        .replace("{reason}", report.getReason())
                        .replace("{status}", report.getStatus().id())
                        .replace("{handler}", report.getHandler().isEmpty() ? "-" : report.getHandler()));
                itemKey = "report";
                break;
            }
            case HOLOGRAMS: {
                if (MODULE_CREATE_ENTRY.equals(entry)) {
                    display = colorize("&a&l" + colorizeFor(player, message(player, "hologram-create-title")));
                    lore = colorizeFor(player, message(player, "hologram-create-hint"));
                    itemKey = "hologram-create";
                } else if (MODULE_SETTINGS_ENTRY.equals(entry)) {
                    display = colorize(colorizeFor(player, message(player, "module-settings-row")));
                    lore = colorizeFor(player, message(player, "module-settings-row-hint"));
                    itemKey = "module-setting";
                } else {
                    final Hologram hologram = ess.getHolograms().get(entry);
                    display = colorize("&e&l" + entry);
                    lore = hologram == null ? null : colorizeFor(player, message(player, "hologram-entry-hint")
                            .replace("{world}", hologram.getWorld())
                            .replace("{lines}", String.valueOf(hologram.getLines().size()))
                            .replace("{permission}", hologram.getPermission().isEmpty() ? "-"
                                    : hologram.getPermission()));
                    itemKey = "hologram";
                }
                break;
            }
            case HOLOGRAM_DETAIL: {
                final Hologram hologram = holder.getTarget() == null ? null
                        : ess.getHolograms().get(holder.getTarget());
                if (entry.startsWith(HOLOGRAM_LINE_PREFIX)) {
                    final int index = this.lineIndex(entry);
                    final String text = hologram == null || index < 0 || index >= hologram.getLines().size()
                            ? "" : hologram.getLines().get(index);
                    display = colorize("&e" + text);
                    lore = colorizeFor(player, message(player, "hologram-line-hint"));
                    itemKey = "hologram-line";
                } else {
                    display = colorize("&6&l" + colorizeFor(player, message(player, "hologram-setting-" + entry)));
                    lore = colorizeFor(player, message(player, "hologram-setting-" + entry + "-hint")
                            .replace("{permission}", hologram == null || hologram.getPermission().isEmpty()
                                    ? "-" : hologram.getPermission()));
                    itemKey = "hologram-setting-" + entry;
                }
                break;
            }
            case NPCS: {
                if (MODULE_CREATE_ENTRY.equals(entry)) {
                    display = colorize("&a&l" + colorizeFor(player, message(player, "npc-create-title")));
                    lore = colorizeFor(player, message(player, "npc-create-hint"));
                    itemKey = "npc-create";
                } else if (MODULE_SETTINGS_ENTRY.equals(entry)) {
                    display = colorize(colorizeFor(player, message(player, "module-settings-row")));
                    lore = colorizeFor(player, message(player, "module-settings-row-hint"));
                    itemKey = "module-setting";
                } else {
                    final Npc npc = ess.getNpcs().get(entry);
                    display = colorize("&e&l" + entry);
                    lore = npc == null ? null : colorizeFor(player, message(player, "npc-entry-hint")
                            .replace("{type}", npc.getType().isEmpty() ? ess.getNpcs().defaultType().name()
                                    : npc.getType())
                            .replace("{command}", npc.getCommand().isEmpty() ? "-" : npc.getCommand())
                            .replace("{permission}", npc.getPermission().isEmpty() ? "-" : npc.getPermission()));
                    itemKey = "npc";
                }
                break;
            }
            case NPC_DETAIL: {
                final Npc npc = holder.getTarget() == null ? null : ess.getNpcs().get(holder.getTarget());
                display = colorize("&6&l" + colorizeFor(player, message(player, "npc-setting-" + entry)));
                lore = colorizeFor(player, message(player, "npc-setting-" + entry + "-hint")
                        .replace("{value}", npc == null ? "-" : this.npcSettingText(entry, npc)));
                itemKey = "npc-setting-" + entry;
                break;
            }
            case KIT_SETTINGS: {
                if (MODULE_SETTINGS_ENTRY.equals(entry)) {
                    display = colorize(colorizeFor(player, message(player, "module-settings-row")));
                    lore = colorizeFor(player, message(player, "module-settings-row-hint"));
                    itemKey = "module-setting";
                } else if (MODULE_CREATE_ENTRY.equals(entry)) {
                    display = colorize("&a&l" + colorizeFor(player, message(player, "kit-create-title")));
                    lore = colorizeFor(player, message(player, "kit-create-hint"));
                    itemKey = "kit-create";
                } else {
                    display = colorize("&e&l" + entry);
                    lore = colorizeFor(player, message(player, "kit-settings-entry-hint")
                            .replace("{items}", String.valueOf(ess.getKits().kitItems(entry).size()))
                            .replace("{delay}", String.valueOf(ess.getKits().kitDelay(entry))));
                    itemKey = "kit";
                }
                break;
            }
            case KIT_SETTINGS_DETAIL: {
                final String kit = holder.getTarget();
                if (entry.startsWith(KIT_ITEM_PREFIX)) {
                    final int index = this.kitItemIndex(entry);
                    final List<String> items = kit == null ? Collections.<String>emptyList() : ess.getKits().kitItems(kit);
                    final String text = index < 0 || index >= items.size() ? "" : items.get(index);
                    display = colorize("&e" + text);
                    lore = colorizeFor(player, message(player, "kit-item-hint"));
                    itemKey = "kit-item";
                } else {
                    display = colorize("&6&l" + colorizeFor(player, message(player, "kit-setting-" + entry)));
                    lore = colorizeFor(player, message(player, "kit-setting-" + entry + "-hint")
                            .replace("{value}", kit == null ? "-" : String.valueOf(ess.getKits().kitDelay(kit))));
                    itemKey = "kit-setting-" + entry;
                }
                break;
            }
            case WARP_SETTINGS: {
                if (MODULE_SETTINGS_ENTRY.equals(entry)) {
                    display = colorize(colorizeFor(player, message(player, "module-settings-row")));
                    lore = colorizeFor(player, message(player, "module-settings-row-hint"));
                    itemKey = "module-setting";
                } else if (MODULE_CREATE_ENTRY.equals(entry)) {
                    display = colorize("&a&l" + colorizeFor(player, message(player, "warp-create-title")));
                    lore = colorizeFor(player, message(player, "warp-create-hint"));
                    itemKey = "warp-create";
                } else {
                    final String category = ess.getWarps().getWarpCategory(entry);
                    final String permission = ess.getWarps().getWarpPermission(entry);
                    display = colorize("&e&l" + entry);
                    lore = colorizeFor(player, message(player, "warp-settings-entry-hint")
                            .replace("{world}", String.valueOf(ess.getWarps().getWarpWorld(entry)))
                            .replace("{category}", category.isEmpty() ? "-" : category)
                            .replace("{permission}", permission.isEmpty() ? "-" : permission));
                    itemKey = "warp";
                }
                break;
            }
            case WARP_SETTINGS_DETAIL: {
                final String warp = holder.getTarget();
                display = colorize("&6&l" + colorizeFor(player, message(player, "warp-setting-" + entry)));
                lore = colorizeFor(player, message(player, "warp-setting-" + entry + "-hint")
                        .replace("{category}", warp == null ? "-" : this.orDash(ess.getWarps().getWarpCategory(warp)))
                        .replace("{permission}", warp == null ? "-" : this.orDash(ess.getWarps().getWarpPermission(warp))));
                itemKey = "warp-setting-" + entry;
                break;
            }
            default:
                display = colorize("&e" + entry);
                lore = null;
                itemKey = "fallback";
                break;
        }
        final String category = type == MenuHolder.Type.COMMANDS ? holder.getCategory()
                : type == MenuHolder.Type.PLAYER_DETAIL ? "player" : null;
        return item(itemKey, display, lore, category);
    }

    /**
     * The balance card's lore. Every line is read at render time, so the number a page shows is the
     * number the account holds now, and the limits are the ones /eco would clamp to if it wrote.
     */
    private String economyCardLore(final Player player, final String target, final User account) {
        final List<String> lines = new ArrayList<>();
        lines.add(message(player, "economy-card-player").replace("{player}", target == null ? "" : target));
        if (account == null) {
            lines.add(message(player, "economy-card-unknown"));
        } else {
            lines.add(message(player, "economy-card-balance")
                    .replace("{balance}", NumberUtil.displayCurrency(account.getMoney(), ess)));
            lines.add(message(player, "economy-card-limits")
                    .replace("{min}", NumberUtil.displayCurrency(ess.getSettings().getMinMoney(), ess))
                    .replace("{max}", NumberUtil.displayCurrency(ess.getSettings().getMaxMoney(), ess)));
        }
        lines.add(message(player, "economy-card-refresh"));
        final StringBuilder lore = new StringBuilder();
        for (final String line : lines) {
            if (lore.length() > 0) {
                lore.append('\n');
            }
            lore.append(colorizeFor(player, line));
        }
        return lore.toString();
    }

    /**
     * The kits list says whether the click would hand anything over: /kit refuses
     * on its own cooldown before it looks at the inventory.
     */
    private String kitHint(final Player player, final String kit) {
        final User user = ess.getUser(player);
        if (user == null) {
            return colorizeFor(player, message(player, "kit-hint"));
        }
        try {
            final long nextUse = new Kit(kit, ess).getNextUse(user);
            if (nextUse == 0L) {
                return colorizeFor(player, message(player, "kit-ready"));
            }
            if (nextUse < 0L) {
                return colorizeFor(player, message(player, "kit-once-used"));
            }
            return colorizeFor(player, message(player, "kit-cooldown"));
        } catch (final Exception ex) {
            return colorizeFor(player, message(player, "kit-hint"));
        }
    }

    private String commandLore(final Player player, final GuiCommand command) {
        return commandLore(player, command, null);
    }

    private String commandLore(final Player player, final GuiCommand command, final String target) {
        final StringBuilder usage = new StringBuilder("/").append(command.getCommand());
        for (final String token : command.getArguments()) {
            if (target != null && ("{target}".equals(token) || "{player}".equals(token))) {
                usage.append(' ').append(target);
            } else {
                usage.append(' ').append(token);
            }
        }
        final String base = colorizeFor(player, message(player, "command-hint").replace("{usage}", usage.toString()));
        if (command.isConfirm()) {
            return base + colorizeFor(player, message(player, "confirm-hint"));
        }
        return base;
    }

    private static String titleCase(final String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return value.substring(0, 1).toUpperCase(Locale.ROOT) + value.substring(1);
    }

    private boolean isVisible(final Player viewer, final Player target) {
        if (viewer.equals(target)) {
            return true;
        }
        final User user = ess.getUser(target);
        return user != null && !user.isHidden() && !user.isHiddenFrom(viewer);
    }

    private ItemStack item(final String configKey, final String display, final String lore) {
        return item(configKey, display, lore, null);
    }

    private ItemStack item(final String configKey, final String display, final String lore, final String fallbackKey) {
        final EssenceConfiguration config = ess.getGuiConfig().getConfig();
        String materialName = config.getString("items." + configKey, "");
        if (materialName.isEmpty() && fallbackKey != null) {
            materialName = config.getString("items.cmd-" + fallbackKey, "");
        }
        if (materialName.isEmpty() && fallbackKey != null) {
            materialName = config.getString("items." + fallbackKey, "");
        }
        if (materialName.isEmpty()) {
            materialName = config.getString("items.fallback", "STONE");
        }
        Material material = Material.matchMaterial(materialName);
        if (material == null) {
            materialName = config.getString("items.fallback", "STONE");
            material = Material.matchMaterial(materialName);
            if (material == null) {
                material = Material.STONE;
            }
        }
        final ItemStack stack = new ItemStack(material, 1);
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(display);
            if (lore != null && !lore.isEmpty()) {
                final List<String> lines = new ArrayList<>();
                for (final String line : lore.split("\n")) {
                    lines.add(line);
                }
                meta.setLore(lines);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private String title(final Player player, final MenuHolder.Type type, final int page, final String target, final String category) {
        String configKey = "titles." + type.name().toLowerCase(Locale.ROOT).replace('_', '-');
        if (type == MenuHolder.Type.COMMANDS) {
            configKey = "titles.commands";
        }
        if (type == MenuHolder.Type.PLAYERS && PURPOSE_ECONOMY.equals(category)) {
            // The shared picker says which screen it is picking for, so the two purposes never
            // look like the same list.
            configKey = "titles.economy";
        }
        String raw = ess.getGuiConfig().getConfig().getString(configKey, "&6Essence");
        raw = raw.replace("{page}", page > 0 ? "&8(&7" + (page + 1) + "&8)" : "");
        raw = raw.replace("{category}", category == null ? "" : titleCase(category));
        raw = raw.replace("{player}", target == null ? "" : target);
        raw = raw.replace("{target}", target == null ? "" : target);
        raw = raw.replace("{home}", target == null ? "" : target);
        raw = raw.replace("{warp}", target == null ? "" : target);
        raw = raw.replace("{search}", type == MenuHolder.Type.SEARCH && target != null ? target : "");

        if (raw.contains("{balance}")) {
            final User account = economyTarget(target);
            raw = raw.replace("{balance}", account == null ? "" : NumberUtil.displayCurrency(account.getMoney(), ess));
        }
        raw = raw.replace("{file}", target == null ? "" : target);
        return colorizeFor(player, raw);
    }

    private String label(final Player player, final String prefix, final String entry, final String fallback) {
        final String key = "labels." + prefix + "-" + entry.replace(' ', '-');
        final String configured = configMessage(key, "");
        return colorizeFor(player, configured.isEmpty() ? fallback : configured);
    }

    private String message(final Player player, final String key) {
        return configMessage("messages." + key, "");
    }

    private String configMessage(final String path, final String def) {
        return ess.getGuiConfig().getConfig().getString(path, def);
    }

    private String colorizeFor(final Player player, final String input) {
        return colorize(PlaceholderSupport.setPlaceholders(player, input));
    }

    private static String colorize(final String input) {
        return input == null ? "" : ChatColor.translateAlternateColorCodes('&', input);
    }

    private static final class PendingAction {
        private final String key;
        private final long at;

        private PendingAction(final String key, final long at) {
            this.key = key;
            this.at = at;
        }
    }

    /** What a menu does with the answer when the answer is not an argument to a command. */
    private interface PromptAnswer {
        void accept(Player player, List<String> answers);
    }

    private static final class PendingInput {
        private final GuiCommand command;
        private final String target;
        /** The row the screen stood on, for a row whose arguments name it. */
        private final String entry;
        private final List<String> prompts;
        private final List<String> answers;
        private final long expiresAt;
        private final boolean useSign;
        private final Location signLocation;
        /** What the prompt names as its subject: the command with its target, or the screen asking. */
        private final String hint;
        /** Runs instead of a command when this question belongs to a screen rather than to an entry. */
        private final PromptAnswer answer;

        private PendingInput(final GuiCommand command, final String target, final String entry,
                             final List<String> prompts, final List<String> answers, final long expiresAt,
                             final boolean useSign, final Location signLocation, final String hint,
                             final PromptAnswer answer) {
            this.command = command;
            this.target = target;
            this.entry = entry;
            this.prompts = prompts;
            this.answers = answers;
            this.expiresAt = expiresAt;
            this.useSign = useSign;
            this.signLocation = signLocation;
            this.hint = hint;
            this.answer = answer;
        }
    }
}
