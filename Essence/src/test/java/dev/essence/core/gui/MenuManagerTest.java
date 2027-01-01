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
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.craftbukkit.SetExpFix;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Firework;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the behaviour of the built-in menu: how many pages a list of entries takes, which slot
 * each entry occupies, what the inventory is built like, and what a click does. Clicks are fed
 * to {@link MenuManager#handleClick} with the same raw slot and click type that
 * {@link MenuListener} passes on from a real {@code InventoryClickEvent}.
 *
 * <p>One server and one plugin load for the class: enabling Essence registers the whole command
 * and permission set plus scheduled tasks, and repeating that per test method exhausts the test
 * worker heap. {@code Essence.TESTING} is cleared again after the load because the menu gates
 * commands through the real permission handler, and the TESTING override makes every check fail,
 * which would hide every permission-gated entry from every menu.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MenuManagerTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private World world;
    private World farWorld;
    private final List<PlayerMock> created = new ArrayList<>();
    /** What players said, recorded from the synchronous chat event {@code Player#chat} fires. */
    private final List<String> chats = new ArrayList<>();
    private int serial;
    /** Every user-facing menu label this unit moved into gui.yml, with the text an unchanged server keeps. */
    private static final String[][] MOVED_LABEL_DEFAULTS = {
        {"labels.main-homes", "&6&lHomes"},
        {"labels.main-warps", "&6&lWarps"},
        {"labels.main-kits", "&6&lKits"},
        {"labels.main-teleport", "&6&lTeleport"},
        {"labels.main-economy", "&6&lEconomy"},
        {"labels.main-moderation", "&6&lModeration"},
        {"labels.main-worlds", "&6&lWorlds"},
        {"labels.main-info", "&6&lInfo"},
        {"labels.main-exp", "&6&lExp"},
        {"labels.main-commands", "&6&lCommands"},
        {"labels.main-warnings", "&6&lWarnings"},
        {"labels.main-mail", "&6&lMail"},
        {"labels.main-settings", "&6&lSettings"},
        {"labels.main-quests", "&6&lQuests"},
        {"labels.main-modules", "&6&lModules"},
        {"labels.main-rewards", "&6&lRewards"},
        {"labels.main-reports", "&6&lReports"},
        {"labels.main-tickets", "&6&lTickets"},
        {"labels.main-staff", "&6&lStaff"},
        {"labels.category-economy", "&6&lEconomy"},
        {"labels.category-moderation", "&6&lModeration"},
        {"labels.category-teleport", "&6&lTeleport"},
        {"labels.category-items", "&6&lItems"},
        {"labels.category-chat", "&6&lChat"},
        {"labels.category-utilities", "&6&lUtilities"},
        {"labels.category-world", "&6&lWorld"},
        {"labels.category-fun", "&6&lFun"},
        {"labels.category-admin", "&6&lAdmin"},
        {"labels.action-whois", "&c&lWhois"},
        {"labels.action-seen", "&c&lSeen"},
        {"labels.action-playtime", "&c&lPlaytime"},
        {"labels.action-getpos", "&c&lGetpos"},
        {"labels.action-balance", "&c&lBalance"},
        {"labels.action-pay", "&c&lPay"},
        {"labels.action-eco-give", "&c&lEco give"},
        {"labels.action-eco-take", "&c&lEco take"},
        {"labels.action-invsee", "&c&lInvsee"},
        {"labels.action-enderchest", "&c&lEnderchest"},
        {"labels.action-clearinventory", "&c&lClearinventory"},
        {"labels.action-tphere", "&c&lTphere"},
        {"labels.action-tp", "&c&lTp"},
        {"labels.action-gamemode", "&c&lGamemode"},
        {"labels.action-heal", "&c&lHeal"},
        {"labels.action-feed", "&c&lFeed"},
        {"labels.action-exp", "&c&lExp"},
        {"labels.action-warn", "&c&lWarn"},
        {"labels.action-mute", "&c&lMute"},
        {"labels.action-unmute", "&c&lUnmute"},
        {"labels.action-togglejail", "&c&lTogglejail"},
        {"labels.action-jail", "&c&lJail"},
        {"labels.action-kick", "&c&lKick"},
        {"labels.action-ban", "&c&lBan"},
        {"labels.action-tempban", "&c&lTempban"},
        {"labels.action-kill", "&c&lKill"},
        {"labels.action-sudo", "&c&lSudo"},
        {"labels.action-sudo-chat", "&c&lSudo chat"},
        {"labels.action-sudo-silent", "&c&lSudo silent"},
        {"labels.action-mail-send", "&c&lMail send"},
        {"labels.economy-give", "&a&lGive"},
        {"labels.economy-take", "&a&lTake"},
        {"labels.economy-set", "&a&lSet"},
        {"labels.nav-previous", "&f&l« Previous"},
        {"labels.nav-next", "&f&lNext »"},
        {"labels.nav-back", "&c&lBack"},
        {"labels.nav-close", "&7&lClose"},
        {"labels.button-search", "&b&lSearch"},
        {"labels.button-search-again", "&b&lSearch Again"},
        {"labels.button-economy-commands", "&6&lEconomy Commands"},
        {"labels.button-config-add-entry", "&a&l+ Add entry"},
        {"messages.config-new-entry-suffix", " (new entry)"},
        {"messages.config-condensed-suffix", " (+{count} chars)"},
        {"messages.npc-cooldown-default", "default ({ms} ms)"},
        {"messages.npc-cooldown-ms", "{value} ms"},
        {"messages.sign-unavailable", "&cSign editor unavailable — type the answer in chat instead."},
    };


    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("menuWorld");
        this.farWorld = this.server.addSimpleWorld("farWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
        this.server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.MONITOR)
            public void onPlayerChat(final PlayerChatEvent event) {
                chats.add(event.getMessage());
            }
        }, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        // onDisable asks a provider whether the server is stopping unless TESTING short-circuits it.
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * A TESTING load skips the metrics wrapper, yet {@code Essence#onCommand} marks every command
     * on it before dispatching. Without a stub, every click that runs a command dies there.
     *
     * <p>The stub keeps a real registry: {@code MetricsAccess.add} writes the GUI-open counter
     * through {@code getRegistry()} before it null-checks anything, and the wrapper holds that
     * registry in a final field, so a mock that answers null for it would fail on a call the
     * plugin never makes.</p>
     */
    private void stubMetrics() {
        final MetricsWrapper metrics = Mockito.mock(MetricsWrapper.class);
        Mockito.when(metrics.getRegistry()).thenReturn(new MetricsRegistry());
        try {
            final Field field = Essence.class.getDeclaredField("metrics");
            field.setAccessible(true);
            field.set(this.ess, metrics);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer holds its metrics wrapper in a metrics field", ex);
        }
    }

    @Test
    public void mainMenuIsOnePageOfEntriesOverAFiller() {
        final PlayerMock player = this.player("Steve");
        player.setOp(true);
        this.menus.openMain(player);

        final MenuHolder holder = this.holder(player);
        final Inventory top = player.getOpenInventory().getTopInventory();
        assertEquals(MenuHolder.Type.MAIN, holder.getType());
        assertEquals(0, holder.getPage());
        assertEquals(Arrays.asList("homes", "warps", "kits", "teleport", "economy", "moderation",
                "worlds", "info", "exp", "commands", "warnings", "mail", "settings", "quests", "modules", "rewards",
                "reports", "tickets", "staff"),
                holder.getEntries(),
                "the main menu carries one tab per family, in its own order");
        assertEquals(54, top.getSize());

        final String title = player.getOpenInventory().getTitle();
        assertTrue(title.contains("Essence"), "the title names the plugin: " + title);
        assertTrue(title.contains("Menu"), "the title names the menu: " + title);
        assertFalse(title.contains("("), "the first page carries no page counter: " + title);

        for (int slot = 0; slot < holder.getEntries().size(); slot++) {
            assertEquals(this.colored("&6&l" + titleCase(holder.getEntries().get(slot))), this.name(top.getItem(slot)),
                    "entry slot " + slot + " holds the entry at that index");
        }

        int filled = 0;
        for (int slot = 0; slot < top.getSize(); slot++) {
            final ItemStack stack = top.getItem(slot);
            assertNotNull(stack, "every slot is filled: " + slot);
            if (this.isFiller(stack)) {
                filled++;
            }
        }
        // 54 slots - one per entry - Back - Close; a menu of one page shows no page buttons.
        assertEquals(54 - holder.getEntries().size() - 2, filled,
                "the filler covers everything the entries and the footer do not");
        assertEquals(this.colored("&c&lBack"), this.name(top.getItem(MenuHolder.SLOT_BACK)));
        assertEquals(this.colored("&7&lClose"), this.name(top.getItem(MenuHolder.SLOT_CLOSE)));
        assertTrue(this.isFiller(top.getItem(MenuHolder.SLOT_PREVIOUS)), "no previous button on the first page");
        assertTrue(this.isFiller(top.getItem(MenuHolder.SLOT_NEXT)), "no next button when one page holds everything");
    }

    @Test
    public void clickingAMainEntryOpensTheCategoryList() {
        final PlayerMock player = this.player("Op");
        player.setOp(true);
        this.menus.openMain(player);
        final MenuHolder main = this.holder(player);
        final int slot = main.getEntries().indexOf("commands");
        assertTrue(slot >= 0, "the main menu lists the command categories entry");

        this.menus.handleClick(player, main, slot, ClickType.LEFT);

        final MenuHolder categories = this.holder(player);
        assertEquals(MenuHolder.Type.CATEGORIES, categories.getType());
        assertEquals(GuiCommandRegistry.CATEGORIES, categories.getEntries(),
                "an operator sees every command category");
        assertEquals(0, categories.getPage());
    }

    @Test
    public void homesPastOnePageShowPageButtonsOnlyWhereTheyWork() {
        final PlayerMock player = this.player("Homey");
        player.addAttachment(this.ess, "essence.home", true);
        final User user = this.ess.getUser(player);
        for (int i = 0; i < 50; i++) {
            user.setHome(this.homeName(i), new Location(this.world, i, 64, i));
        }
        assertEquals(50, user.getHomes().size());

        this.menus.open(player, MenuHolder.Type.HOMES, 0);
        final MenuHolder first = this.holder(player);
        assertEquals(0, first.getPage());
        assertEquals(50, first.getEntries().size());
        this.assertPageLayout(first);
        assertTrue(this.isFiller(first.getInventory().getItem(MenuHolder.SLOT_PREVIOUS)),
                "nothing to go back to on the first page");
        assertEquals(this.colored("&f&lNext »"), this.name(first.getInventory().getItem(MenuHolder.SLOT_NEXT)),
                "the first page of two offers Next");

        this.menus.handleClick(player, first, MenuHolder.SLOT_NEXT, ClickType.LEFT);

        final MenuHolder second = this.holder(player);
        assertEquals(1, second.getPage(), "Next moves to the second page");
        assertEquals(50, second.getEntries().size());
        this.assertPageLayout(second);
        assertEquals(this.colored("&f&l« Previous"), this.name(second.getInventory().getItem(MenuHolder.SLOT_PREVIOUS)),
                "the last page offers Previous");
        assertTrue(this.isFiller(second.getInventory().getItem(MenuHolder.SLOT_NEXT)), "the last page has no Next");

        final List<String> seen = new ArrayList<>();
        seen.addAll(this.renderedEntries(first));
        seen.addAll(this.renderedEntries(second));
        assertEquals(first.getEntries(), seen, "every home lands on exactly one slot across the two pages");
    }

    @Test
    public void pageRequestsOutsideTheRangeAreClamped() {
        final PlayerMock player = this.player("Homey");
        player.addAttachment(this.ess, "essence.home", true);
        player.addAttachment(this.ess, "essence.warp", true);
        final User user = this.ess.getUser(player);
        for (int i = 0; i < 50; i++) {
            user.setHome(this.homeName(i), new Location(this.world, i, 64, i));
        }

        this.menus.open(player, MenuHolder.Type.HOMES, 99);
        assertEquals(1, this.holder(player).getPage(), "a page past the end lands on the last page");

        this.menus.open(player, MenuHolder.Type.HOMES, -4);
        assertEquals(0, this.holder(player).getPage(), "a negative page lands on the first page");

        this.menus.open(player, MenuHolder.Type.WARPS, 7);
        final MenuHolder empty = this.holder(player);
        assertEquals(0, empty.getPage(), "a page past the end stays on page 0 when the list is short");
        assertEquals(empty.getEntries().size(), this.renderedEntries(empty).size(),
                "a short menu renders one item per entry");
    }

    @Test
    public void everyCommandInEveryCategoryLandsOnExactlyOneSlot() {
        final PlayerMock player = this.player("Op");
        player.setOp(true);

        for (final String category : GuiCommandRegistry.CATEGORIES) {
            final List<String> expected = this.catalogue(category);
            this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, category, MenuHolder.Type.CATEGORIES);
            assertEquals(expected, this.holder(player).getEntries(),
                    "an operator sees every command of the " + category + " category");

            final int pages = (expected.size() + MenuHolder.PAGE_SIZE - 1) / MenuHolder.PAGE_SIZE;
            final List<String> rendered = new ArrayList<>();
            for (int page = 0; page < pages; page++) {
                this.menus.open(player, MenuHolder.Type.COMMANDS, page, null, category,
                        MenuHolder.Type.CATEGORIES);
                final MenuHolder holder = this.holder(player);
                assertEquals(page, holder.getPage());
                this.assertPageLayout(holder);
                rendered.addAll(this.renderedEntries(holder));
            }
            assertEquals(expected, rendered, "every " + category + " command lands on exactly one slot");
            assertEquals(rendered.size(), new LinkedHashSet<>(rendered).size(),
                    "no " + category + " command is rendered twice");
        }
    }

    /**
     * The category's entries as this server offers them: neither addon is installed here, so the
     * seven addon commands are not among what can be clicked, and the voting module ships off, so
     * its two rows are not offered either. Both omissions are pinned by
     * {@link #addonEntriesAreHiddenWhileTheirAddonIsMissing} and by
     * {@link GuiRowClickAuditTest}.
     */
    private List<String> catalogue(final String category) {
        final List<String> ids = new ArrayList<>();
        for (final GuiCommand command : GuiCommandRegistry.forCategory(category)) {
            final String word = command.getCommand().split(" ")[0];
            if (!isAddonCommand(command) && this.ess.getModules().isCommandEnabled(word)) {
                ids.add(command.getId());
            }
        }
        return ids;
    }

    /** The commands only an addon plugin declares; this server has neither enabled. */
    private static boolean isAddonCommand(final GuiCommand command) {
        final String name = command.getCommand();
        return "discord".equals(name) || "discordbroadcast".equals(name) || "link".equals(name)
                || "unlink".equals(name) || "setxmpp".equals(name) || "xmpp".equals(name)
                || "xmppspy".equals(name);
    }

    @Test
    public void clickingACommandEntryRunsThatCommand() {
        final PlayerMock player = this.player("Op");
        player.setOp(true);
        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.MODERATION,
                MenuHolder.Type.CATEGORIES);
        final MenuHolder holder = this.holder(player);
        final int slot = holder.getEntries().indexOf("socialspy");
        assertTrue(slot >= 0, "the moderation menu lists /socialspy");
        assertFalse(this.ess.getUser(player).isSocialSpyEnabled(), "social spy starts off");

        this.menus.handleClick(player, holder, slot, ClickType.LEFT);

        assertTrue(this.ess.getUser(player).isSocialSpyEnabled(),
                "the click ran /socialspy itself, not just the menu");
        assertFalse(this.isMenuOpen(player), "the menu closes after the command runs");
    }

    @Test
    public void clickingACommandWithoutPermissionIsRefused() {
        final PlayerMock player = this.player("Bystander");
        player.setOp(true);
        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.MODERATION,
                MenuHolder.Type.CATEGORIES);
        final MenuHolder holder = this.holder(player);
        final int slot = holder.getEntries().indexOf("jails");
        assertTrue(slot >= 0, "the moderation menu lists /jails for an operator");

        // The menu was built while permitted, so this click reaches the guard on its own.
        player.setOp(false);
        this.menus.handleClick(player, holder, slot, ClickType.LEFT);

        assertEquals(this.colored(this.guiMessage("no-permission")), player.nextMessage(),
                "the menu refuses the click with its own no-permission message");
        assertNull(player.nextMessage(), "nothing else is sent, so /jails never ran");
        assertSame(holder, this.holder(player), "the refused click leaves the menu open");
    }

    @Test
    public void clickingAHomesEntryRunsTheHomeCommandAndClosesTheMenu() {
        final PlayerMock player = this.player("Homey");
        player.addAttachment(this.ess, "essence.home", true);
        final User user = this.ess.getUser(player);
        user.setHome("h07", new Location(this.world, 7, 64, 7));
        this.menus.open(player, MenuHolder.Type.HOMES, 0);
        final MenuHolder holder = this.holder(player);
        final int slot = holder.getEntries().indexOf("h07");
        assertEquals(0, slot, "the only home sits in the first entry slot");

        this.menus.handleClick(player, holder, slot, ClickType.LEFT);

        assertFalse(this.isMenuOpen(player), "the menu closes after the entry runs");
    }

    /**
     * /home refuses a home in another world without {@code essence.worlds.<world>} while
     * {@code world-home-permissions} is on, so the screen must not offer one either.
     */
    @Test
    public void homesInAWorldThePlayerCannotEnterAreNotListed() {
        final PlayerMock player = this.player("Homey");
        player.addAttachment(this.ess, "essence.home", true);
        this.ess.getUser(player).setHome("farm", new Location(this.farWorld, 3, 64, 3));

        this.setWorldHomePermissions(true);
        try {
            this.menus.open(player, MenuHolder.Type.HOMES, 0);
            assertFalse(this.holder(player).getEntries().contains("farm"),
                    "a home /home would refuse is not listed");

            player.addAttachment(this.ess, "essence.worlds.farWorld", true);
            this.menus.open(player, MenuHolder.Type.HOMES, 0);
            assertTrue(this.holder(player).getEntries().contains("farm"),
                    "the home is listed once its world is authorized");
        } finally {
            this.setWorldHomePermissions(false);
        }
    }

    /**
     * A menu built while the gate allowed the home can still be clicked after it closes, so the
     * click path repeats the command's check and answers with the command's own refusal.
     */
    @Test
    public void clickingAHomeTheCommandWouldRefuseIsRefusedWithTheCommandMessage() {
        final PlayerMock player = this.player("Homey");
        player.addAttachment(this.ess, "essence.home", true);
        this.ess.getUser(player).setHome("farm", new Location(this.farWorld, 3, 64, 3));
        player.teleport(new Location(this.world, 0, 64, 0));

        this.menus.open(player, MenuHolder.Type.HOMES, 0);
        final MenuHolder holder = this.holder(player);
        final int slot = holder.getEntries().indexOf("farm");
        assertEquals(0, slot, "the gate is open, so the home sits in the first entry slot");

        this.setWorldHomePermissions(true);
        try {
            final Location before = player.getLocation().clone();
            this.server.dispatchCommand(player, "home farm");
            final String commandSays = player.nextMessage();
            assertNotNull(commandSays, "the command refuses the teleport");

            this.menus.handleClick(player, holder, slot, ClickType.LEFT);

            assertEquals(commandSays, player.nextMessage(), "the screen answers with the command's own message");
            assertNull(player.nextMessage(), "the screen sends the refusal once");
            assertEquals(before, player.getLocation(), "the refused click teleports nobody");
            assertSame(holder, this.holder(player), "the refused click leaves the menu open");
        } finally {
            this.setWorldHomePermissions(false);
        }
    }

    /** /time refuses without {@code essence.time.set}, whatever the entry's id looks like. */
    @Test
    public void anEntryWhoseCommandNeedsAnotherNodeIsHiddenWithoutIt() {
        final PlayerMock player = this.player("Timely");
        player.addAttachment(this.ess, "essence.time", true);

        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.WORLD,
                MenuHolder.Type.CATEGORIES);
        assertFalse(this.holder(player).getEntries().contains("time"),
                "the screen hides /time while the command would refuse it for want of essence.time.set");

        player.addAttachment(this.ess, "essence.time.set", true);
        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.WORLD,
                MenuHolder.Type.CATEGORIES);
        assertTrue(this.holder(player).getEntries().contains("time"),
                "the entry appears once the command's own node is held");
    }

    /**
     * A category row is the viewer's own command, so the {@code .others} node its player-page twin needs must
     * not gate it: {@code essence.kit.others} is what the player page asks for before acting on somebody else,
     * and demanding it here kept the Kit row out of the items list for every player who may run {@code /kit}.
     */
    @Test
    public void aCategoryRowIsOfferedWithoutTheOthersNodeItsPlayerPageNeeds() {
        final PlayerMock player = this.player("Kitter");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.kit", true);

        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.ITEMS,
                MenuHolder.Type.CATEGORIES);
        assertTrue(this.holder(player).getEntries().contains("kit"),
                "a player who may run /kit sees no Kit row: the row asked for essence.kit.others");
    }

    /** A button that dispatches an addon command is a no-op when that addon is not installed. */
    @Test
    public void addonEntriesAreHiddenWhileTheirAddonIsMissing() {
        final PlayerMock player = this.player("Op");
        player.setOp(true);
        final List<String> addonIds = Arrays.asList("discord", "discordbroadcast", "link", "unlink",
                "setxmpp", "xmpp", "xmppspy");

        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.ADMIN,
                MenuHolder.Type.CATEGORIES);
        final List<String> withoutAddons = this.holder(player).getEntries();
        for (final String id : addonIds) {
            assertFalse(withoutAddons.contains(id), "the menu leaves out /" + id + " while its addon is missing");
            assertNotNull(GuiCommandRegistry.get(id), "the catalogue keeps /" + id + " for the addon that declares it");
        }
        assertTrue(withoutAddons.contains("essence"), "the rest of the admin category is still listed");
    }

    /** nyan and moo are /essence tree nodes, not Bukkit commands; the buttons must run them. */
    @Test
    public void clickingTheMooEntryRunsTheEssenceTreeNode() {
        final PlayerMock player = this.player("Op");
        player.setOp(true);
        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.FUN,
                MenuHolder.Type.CATEGORIES);
        final MenuHolder holder = this.holder(player);
        final int slot = holder.getEntries().indexOf("moo");
        assertTrue(slot >= 0, "the fun menu lists moo for an operator");

        this.menus.handleClick(player, holder, slot, ClickType.LEFT);

        assertNotNull(player.nextMessage(), "the click ran /essence moo, which answers with its own message");
        assertFalse(this.isMenuOpen(player), "the menu closes after the command runs");
    }

    @Test
    public void fillerAndEmptySlotsDoNothing() {
        final PlayerMock player = this.player("Homey");
        player.addAttachment(this.ess, "essence.home", true);
        final User user = this.ess.getUser(player);
        user.setHome("only", new Location(this.world, 1, 64, 1));
        this.menus.open(player, MenuHolder.Type.HOMES, 0);
        final MenuHolder holder = this.holder(player);
        final int[] slots = {1, 20, MenuHolder.SLOT_PREVIOUS, MenuHolder.SLOT_NEXT};

        for (final int slot : slots) {
            this.menus.handleClick(player, holder, slot, ClickType.LEFT);
            assertNull(player.nextMessage(), "slot " + slot + " sends nothing");
            assertSame(holder, this.holder(player), "slot " + slot + " leaves the menu open");
        }
    }

    @Test
    public void slotIndicesOutsideTheMenuAreIgnored() {
        final PlayerMock player = this.player("Homey");
        player.addAttachment(this.ess, "essence.home", true);
        final User user = this.ess.getUser(player);
        user.setHome("only", new Location(this.world, 1, 64, 1));
        this.menus.open(player, MenuHolder.Type.HOMES, 0);
        final MenuHolder holder = this.holder(player);

        final int[] slots = {54, 89, -1};
        for (final int slot : slots) {
            this.menus.handleClick(player, holder, slot, ClickType.LEFT);
            assertNull(player.nextMessage(), "slot " + slot + " sends nothing");
            assertSame(holder, this.holder(player), "slot " + slot + " leaves the menu open");
        }
    }

    /**
     * The page asks the question the dispatcher asks: a player holding the menu permission but not
     * the node /eco is authorized on sees no action, and a page built while the node was held is
     * refused on click with the command's own denial, naming the same node.
     */
    @Test
    public void theEconomyPageRefusesInTheWordsTheCommandUses() {
        final PlayerMock player = this.player("Cashier");
        final PlayerMock target = this.player("Payer");
        player.addAttachment(this.ess, "essence.gui.use", true);
        final PermissionAttachment granted = player.addAttachment(this.ess, "essence.eco", true);

        this.menus.open(player, MenuHolder.Type.ECONOMY_PLAYER, 0, target.getName(), null,
                MenuHolder.Type.PLAYERS);
        final MenuHolder holder = this.holder(player);
        assertTrue(holder.getEntries().contains("give"), "the page offers the action while essence.eco is held");

        granted.setPermission("essence.eco", false);

        this.server.dispatchCommand(player, "eco give " + target.getName() + " 5");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "the command refuses the give");

        this.menus.handleClick(player, holder, holder.getEntries().indexOf("give"), ClickType.LEFT);

        assertEquals(commandSays, player.nextMessage(),
                "the stale page answers with the command's own denial, same node and same words");
        assertNull(player.nextMessage(), "the refusal is sent once");
        assertEquals(0, this.ess.getUser(target).getMoney().compareTo(BigDecimal.ZERO), "nothing was given");
        assertSame(holder, this.holder(player), "the refused click leaves the page open");

        this.menus.open(player, MenuHolder.Type.ECONOMY_PLAYER, 0, target.getName(), null,
                MenuHolder.Type.PLAYERS);
        assertEquals(commandSays, player.nextMessage(), "the page does not even open without the node");
        assertSame(holder, this.holder(player), "the refused open leaves the stale page in place");
    }

    /** A give typed on the page is /eco give: the balance moves and both sides hear the command's messages. */
    @Test
    public void givingThroughTheEconomyScreenRunsTheEcoGiveCommand() {
        final PlayerMock player = this.player("Cashier");
        final PlayerMock listed = this.player("Payer");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.eco", true);

        this.menus.openEconomy(player, MenuHolder.Type.MAIN);
        final MenuHolder picker = this.holder(player);
        assertEquals(MenuHolder.Type.PLAYERS, picker.getType(), "the family opens on the picker");
        assertTrue(picker.getEntries().contains(listed.getName()), "the picker lists the players, not the commands");

        String chosen = null;
        for (final String name : picker.getEntries()) {
            if (!name.equals(player.getName())) {
                chosen = name;
                break;
            }
        }
        assertNotNull(chosen, "the picker lists someone other than the viewer to manage");
        final int row = picker.getEntries().indexOf(chosen);
        this.menus.handleClick(player, picker, row, ClickType.LEFT);

        final MenuHolder page = this.holder(player);
        assertEquals(MenuHolder.Type.ECONOMY_PLAYER, page.getType(), "the picker opens that player's page");
        assertEquals(chosen, page.getTarget(), "the page is about the player that was clicked");

        final PlayerMock recipient = (PlayerMock) this.server.getPlayerExact(chosen);
        final User account = this.ess.getUser(recipient);
        final String recipientName = account.getName();
        this.setBalance(account, "0");

        final int give = page.getEntries().indexOf("give");
        assertTrue(give >= 0, "the page offers the give action");
        this.menus.handleClick(player, page, give, ClickType.LEFT);
        assertTrue(this.menus.hasPendingSignInput(player), "the button asks for the amount on the menu's prompt");
        assertTrue(this.menus.handleChat(player, "500"), "the answer is taken by that prompt");

        // A finished prompt is dispatched on the next tick. This class must not tick: its plugin was
        // loaded under TESTING, which registers no world-info provider, so the first-join teleport a
        // tick would process fails. Run the very method that tick would have called.
        this.menus.runCommand(player, GuiCommandRegistry.get("economy-detail:give"), chosen,
                Collections.singletonList("500"));

        assertEquals(0, account.getMoney().compareTo(new BigDecimal("500")), "the click typed /eco give");

        final String screenSaid = this.lastMessage(player);
        final List<String> recipientHeard = this.drainMessages(recipient);

        this.setBalance(account, "0");
        this.server.dispatchCommand(player, "eco give " + recipientName + " 500");

        assertEquals(this.lastMessage(player), screenSaid, "the screen sends the command's own confirmation");
        assertEquals(recipientHeard, this.drainMessages(recipient), "the recipient hears what the command says");
        assertEquals(0, account.getMoney().compareTo(new BigDecimal("500")), "the command moved the same balance");
    }

    /**
     * The card is read when the page is opened, never held between clicks: the same page re-reads the
     * balance and the limits the settings allow, and an economy screen that showed a stale number
     * would be worse than the command list it replaced.
     */
    @Test
    public void theEconomyPageReadsTheBalanceAndLimitsWhenItIsOpened() {
        final PlayerMock player = this.player("Cashier");
        final PlayerMock target = this.player("Payer");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.eco", true);

        final User account = this.ess.getUser(target);
        this.setBalance(account, "250");

        this.menus.open(player, MenuHolder.Type.ECONOMY_PLAYER, 0, target.getName(), null,
                MenuHolder.Type.PLAYERS);
        final MenuHolder first = this.holder(player);
        final String before = this.loreOf(first, "balance");
        assertTrue(before.contains(this.money("250")), "the card shows the balance the account holds: " + before);
        assertTrue(before.contains(this.money(this.ess.getSettings().getMaxMoney().toPlainString())),
                "the card shows the maximum a set would clamp to: " + before);
        assertTrue(before.contains(this.money(this.ess.getSettings().getMinMoney().toPlainString())),
                "the card shows the minimum a take refuses to cross: " + before);
        assertTrue(player.getOpenInventory().getTitle().contains(target.getName()),
                "the title names the player: " + player.getOpenInventory().getTitle());

        this.setBalance(account, "975");
        this.menus.handleClick(player, first, first.getEntries().indexOf("balance"), ClickType.LEFT);
        final String after = this.loreOf(this.holder(player), "balance");
        assertTrue(after.contains(this.money("975")), "the card re-reads the balance: " + after);
        assertFalse(after.contains(this.money("250")), "the card does not keep the number it showed before: " + after);
    }

    /** The picker is the one player list: it hands the chosen online player to the screen that asked. */
    @Test
    public void thePlayerPickerHandsTheChosenPlayerToTheScreenThatOpenedIt() {
        final PlayerMock viewer = this.player("Picker");
        final PlayerMock listed = this.player("Picked");
        viewer.addAttachment(this.ess, "essence.gui.use", true);

        this.menus.openPlayers(viewer, "info", MenuHolder.Type.MAIN);
        final MenuHolder picker = this.holder(viewer);
        assertEquals(MenuHolder.Type.PLAYERS, picker.getType(), "the info screen is the shared picker");
        assertTrue(picker.getEntries().contains(listed.getName()), "the picker lists the online player");

        this.menus.handleClick(viewer, picker, picker.getEntries().indexOf(listed.getName()), ClickType.LEFT);

        final MenuHolder detail = this.holder(viewer);
        assertEquals(MenuHolder.Type.PLAYER_DETAIL, detail.getType(),
                "pins MenuManager.openChosenPlayer: the picker opens the player's page, not a command list");
        assertEquals(listed.getName(), detail.getTarget(), "the page is about the player that was chosen");
    }

    /**
     * A search that matches nothing answers plainly and leaves the picker open, rather than throwing or
     * showing an empty chest.
     */
    @Test
    public void aSearchThatMatchesNothingAnswersPlainlyAndKeepsThePicker() {
        final PlayerMock viewer = this.player("Searcher");
        viewer.addAttachment(this.ess, "essence.gui.use", true);

        this.menus.openSearch(viewer, "info", MenuHolder.Type.MAIN);
        assertTrue(this.menus.hasPendingSignInput(viewer),
                "pins MenuManager.openSearch: the question is the menu's own sign-or-chat prompt");
        assertTrue(this.menus.handleChat(viewer, "nobodycalledthisxyz"), "the prompt takes the answer");

        // A prompt's answer is followed up on the next tick, which this class must not run.
        this.menus.openSearchResults(viewer, "nobodycalledthisxyz", "info", MenuHolder.Type.MAIN);

        assertEquals(this.colored(this.guiMessage("search-no-match").replace("{prefix}", "nobodycalledthisxyz")),
                this.lastMessage(viewer),
                "pins MenuManager.openSearchResults: a prefix with no matches says so in one plain line");
        assertEquals(MenuHolder.Type.PLAYERS, this.holder(viewer).getType(),
                "the picker is back in reach after a search that found nothing");
    }

    /**
     * The results are the names that start with the prefix, and a name the server no longer has is
     * marked as stored rather than listed as though the player were there.
     */
    @Test
    public void aSearchListsMatchingOnlineNamesAndMarksStoredOnesOffline() {
        final PlayerMock viewer = this.player("Searcher");
        viewer.addAttachment(this.ess, "essence.gui.use", true);
        final PlayerMock online = this.player("ZedOnline");
        final PlayerMock leaving = this.player("ZedStored");
        final String storedName = leaving.getName();
        leaving.disconnect();
        TestTeardown.settleAsyncWork(this.server);

        this.menus.openSearchResults(viewer, "zed", "info", MenuHolder.Type.MAIN);

        final MenuHolder results = this.holder(viewer);
        assertEquals(MenuHolder.Type.SEARCH, results.getType(), "the matches get their own page");
        assertTrue(results.getEntries().contains(online.getName()),
                "pins MenuManager.searchEntries: an online name that starts with the prefix is listed");
        assertTrue(results.getEntries().contains("offline:" + storedName),
                "a name the server no longer has is listed behind the offline marker: " + results.getEntries());
        for (final String entry : results.getEntries()) {
            assertTrue(entry.startsWith("offline:") || entry.equals(online.getName()),
                    "the prefix filter holds for every result: " + entry);
        }
    }

    /**
     * An action that needs its target online is answered by the command itself when the chosen player
     * is not there: the menu passes the name on and adds no wording of its own.
     */
    @Test
    public void anActionThatNeedsItsTargetOnlineIsRefusedInTheCommandsWords() {
        final PlayerMock viewer = this.player("Cashier");
        final PlayerMock leaving = this.player("GoneGuy");
        final String gone = leaving.getName();
        viewer.addAttachment(this.ess, "essence.gui.use", true);
        viewer.addAttachment(this.ess, "essence.invsee", true);
        leaving.disconnect();
        TestTeardown.settleAsyncWork(this.server);

        this.menus.openSearchResults(viewer, gone.toLowerCase(Locale.ROOT), "info", MenuHolder.Type.MAIN);
        final MenuHolder results = this.holder(viewer);
        final int row = results.getEntries().indexOf("offline:" + gone);
        assertTrue(row >= 0, "the stored player is on the result page");
        this.menus.handleClick(viewer, results, row, ClickType.LEFT);

        final MenuHolder detail = this.holder(viewer);
        assertEquals(MenuHolder.Type.PLAYER_DETAIL, detail.getType(), "the stored name opens the player's page");
        assertEquals(gone, detail.getTarget(), "pins MenuManager.entryName: the marker never reaches the command");
        final int action = detail.getEntries().indexOf("invsee");
        assertTrue(action >= 0, "the action is offered to a caller holding its node");

        this.server.dispatchCommand(viewer, "invsee " + gone);
        final String commandSays = viewer.nextMessage();
        assertNotNull(commandSays, "the command refuses a target who is not online");

        this.menus.handleClick(viewer, detail, action, ClickType.LEFT);

        assertEquals(commandSays, viewer.nextMessage(),
                "pins MenuManager.startCommand: the refusal is the command's own, not the menu's");
    }

    /**
     * A picker built while essence.eco was held can be clicked after it is taken away; the pick is
     * refused with the node the dispatcher would have named.
     */
    @Test
    public void aStalePickIsRefusedWithTheDispatchersNode() {
        final PlayerMock viewer = this.player("Staler");
        final PlayerMock target = this.player("Chosen");
        viewer.addAttachment(this.ess, "essence.gui.use", true);
        final PermissionAttachment granted = viewer.addAttachment(this.ess, "essence.eco", true);

        this.menus.openEconomy(viewer, MenuHolder.Type.MAIN);
        final MenuHolder picker = this.holder(viewer);
        final int row = picker.getEntries().indexOf(target.getName());
        assertTrue(row >= 0, "the economy picker lists the player while essence.eco is held");

        granted.setPermission("essence.eco", false);

        this.server.dispatchCommand(viewer, "eco give " + target.getName() + " 5");
        final String commandSays = viewer.nextMessage();
        assertNotNull(commandSays, "the command refuses the give");

        this.menus.handleClick(viewer, picker, row, ClickType.LEFT);

        assertEquals(commandSays, viewer.nextMessage(),
                "pins MenuManager.canOpen: the stale pick is refused with the dispatcher's own node and wording");
        assertSame(picker, this.holder(viewer), "the refused pick leaves the picker open");
    }

    @Test
    public void backButtonReturnsToTheParentMenu() {
        final PlayerMock player = this.player("Op");
        player.setOp(true);
        this.menus.openCategory(player, GuiCommandRegistry.ECONOMY);
        final MenuHolder commands = this.holder(player);
        assertEquals(MenuHolder.Type.COMMANDS, commands.getType());
        assertEquals(GuiCommandRegistry.ECONOMY, commands.getCategory());

        this.menus.handleClick(player, commands, MenuHolder.SLOT_BACK, ClickType.LEFT);

        final MenuHolder categories = this.holder(player);
        assertEquals(MenuHolder.Type.CATEGORIES, categories.getType(), "Back returns to the category list");
    }

    @Test
    public void closeButtonClosesTheMenu() {
        final PlayerMock player = this.player("Steve");
        this.menus.openMain(player);
        final MenuHolder holder = this.holder(player);

        this.menus.handleClick(player, holder, MenuHolder.SLOT_CLOSE, ClickType.LEFT);

        assertFalse(this.isMenuOpen(player), "Close closes the menu");
    }

    @Test
    public void aPlayerWithoutTheHomeNodeCannotOpenTheHomesScreen() {
        final PlayerMock player = this.player("NoHome");

        this.server.dispatchCommand(player, "home");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/home refuses the player who lacks essence.home");

        this.menus.open(player, MenuHolder.Type.HOMES, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertNull(player.nextMessage(), "the screen sends the refusal once");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void theMainMenuOnlyOffersAScreenItsCommandOpens() {
        final PlayerMock player = this.player("HomesOnly");
        player.addAttachment(this.ess, "essence.home", true);

        this.menus.openMain(player);
        final List<String> entries = this.holder(player).getEntries();
        assertTrue(entries.contains("homes"), "the homes entry is offered with essence.home");
        assertFalse(entries.contains("warps"), "the warps entry waits for essence.warp");

        player.addAttachment(this.ess, "essence.warp", true);
        this.menus.openMain(player);
        assertTrue(this.holder(player).getEntries().contains("warps"),
                "the warps entry appears once the command would run");
    }

    @Test
    public void aHomeOpensItsDetailScreenOnRightClick() {
        final PlayerMock player = this.player("Homey");
        player.setOp(true);
        this.ess.getUser(player).setHome("h07", new Location(this.world, 7, 64, 7));
        this.menus.open(player, MenuHolder.Type.HOMES, 0);
        final MenuHolder homes = this.holder(player);
        final int slot = homes.getEntries().indexOf("h07");

        this.menus.handleClick(player, homes, slot, ClickType.RIGHT);

        final MenuHolder detail = this.holder(player);
        assertEquals(MenuHolder.Type.HOME_DETAIL, detail.getType());
        assertEquals("h07", detail.getTarget(), "the detail screen is about the clicked home");
        assertEquals(Arrays.asList("teleport", "set", "rename", "delete"), detail.getEntries(),
                "an operator sees every action the home commands offer");
    }

    @Test
    public void aHomeDetailDeleteRunsTheCommandTheScreenNames() {
        final PlayerMock player = this.player("Homey");
        player.setOp(true);
        final User user = this.ess.getUser(player);
        user.setHome("h07", new Location(this.world, 7, 64, 7));

        this.menus.open(player, MenuHolder.Type.HOME_DETAIL, 0, "h07", null, MenuHolder.Type.HOMES);
        final MenuHolder detail = this.holder(player);
        final int slot = detail.getEntries().indexOf("delete");
        this.menus.handleClick(player, detail, slot, ClickType.LEFT);
        assertTrue(user.getHomes().contains("h07"), "the first click only asks for confirmation");

        this.menus.handleClick(player, detail, slot, ClickType.LEFT);

        assertFalse(user.getHomes().contains("h07"), "the confirmed delete ran /delhome h07");
    }

    @Test
    public void aHomeDetailRenameAsksForTheNewNameBeforeItRunsAnything() {
        final PlayerMock player = this.player("Homey");
        player.setOp(true);
        this.ess.getUser(player).setHome("h07", new Location(this.world, 7, 64, 7));

        this.menus.open(player, MenuHolder.Type.HOME_DETAIL, 0, "h07", null, MenuHolder.Type.HOMES);
        final MenuHolder detail = this.holder(player);
        this.menus.handleClick(player, detail, detail.getEntries().indexOf("rename"), ClickType.LEFT);

        // The question is a sign on Paper and chat elsewhere; either way the entry is
        // waiting for an answer, and that answer is the new name.
        assertTrue(this.menus.handleChat(player, "base"), "rename waits for and takes a new name");
    }

    @Test
    public void aWarpDetailInfoRunsTheCommandTheScreenNames() throws Exception {
        final PlayerMock player = this.player("Warpy");
        player.setOp(true);
        this.ess.getWarps().setWarp("market", new Location(this.world, 5, 64, 5));

        this.menus.open(player, MenuHolder.Type.WARP_DETAIL, 0, "market", null, MenuHolder.Type.WARPS);
        final MenuHolder detail = this.holder(player);
        this.menus.handleClick(player, detail, detail.getEntries().indexOf("info"), ClickType.LEFT);

        final String first = player.nextMessage();
        assertNotNull(first, "/warpinfo sends its header");
        assertTrue(first.contains("market"), "the info action ran /warpinfo market: " + first);
    }

    @Test
    public void aHomeDetailActionRefusesWithTheCommandOwnMessage() {
        final PlayerMock player = this.player("Homey");
        player.setOp(true);
        final User user = this.ess.getUser(player);
        user.setHome("h07", new Location(this.world, 7, 64, 7));
        this.menus.open(player, MenuHolder.Type.HOME_DETAIL, 0, "h07", null, MenuHolder.Type.HOMES);
        final MenuHolder detail = this.holder(player);
        final int slot = detail.getEntries().indexOf("delete");
        assertTrue(slot >= 0, "an operator sees the delete action");

        // The detail screen was built while the node was held, so the click reaches its own guard.
        player.setOp(false);
        this.server.dispatchCommand(player, "delhome h07");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/delhome refuses the player who lacks essence.delhome");

        this.menus.handleClick(player, detail, slot, ClickType.LEFT);

        assertEquals(commandSays, player.nextMessage(),
                "the screen answers with the command's own noPerm line");
        assertNull(player.nextMessage(), "the refusal is sent once");
        assertTrue(user.getHomes().contains("h07"), "the refused action deleted nothing");
        assertSame(detail, this.holder(player), "the refused click leaves the menu open");
    }

    @Test
    public void aHomeDetailOnlyShowsActionsTheCommandWouldAccept() {
        final PlayerMock player = this.player("Homey");
        player.addAttachment(this.ess, "essence.home", true);

        this.menus.open(player, MenuHolder.Type.HOME_DETAIL, 0, "h07", null, MenuHolder.Type.HOMES);
        assertEquals(Arrays.asList("teleport"), this.holder(player).getEntries(),
                "only the action whose node is held is offered");

        player.addAttachment(this.ess, "essence.renamehome", true);
        this.menus.open(player, MenuHolder.Type.HOME_DETAIL, 0, "h07", null, MenuHolder.Type.HOMES);
        assertEquals(Arrays.asList("teleport", "rename"), this.holder(player).getEntries(),
                "the rename action appears with essence.renamehome");
    }

    @Test
    public void aPlayerWithoutTheWarpNodeCannotOpenTheWarpsScreen() throws Exception {
        final PlayerMock player = this.player("NoWarp");
        this.ess.getWarps().setWarp("market", new Location(this.world, 5, 64, 5));

        this.server.dispatchCommand(player, "warp market");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/warp refuses the player who lacks essence.warp");

        this.menus.open(player, MenuHolder.Type.WARPS, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void aWarpOpensItsDetailScreenOnRightClick() throws Exception {
        final PlayerMock player = this.player("Warpy");
        player.setOp(true);
        this.ess.getWarps().setWarp("market", new Location(this.world, 5, 64, 5));
        this.menus.open(player, MenuHolder.Type.WARPS, 0);
        final MenuHolder warps = this.holder(player);
        final int slot = warps.getEntries().indexOf("market");

        this.menus.handleClick(player, warps, slot, ClickType.RIGHT);

        final MenuHolder detail = this.holder(player);
        assertEquals(MenuHolder.Type.WARP_DETAIL, detail.getType());
        assertEquals("market", detail.getTarget(), "the detail screen is about the clicked warp");
        assertEquals(Arrays.asList("teleport", "info", "set", "delete"), detail.getEntries(),
                "an operator sees every action the warp commands offer");
    }

    @Test
    public void aWarpThePerWarpNodeDoesNotCoverIsNotListed() throws Exception {
        final PlayerMock player = this.player("Warpy");
        player.addAttachment(this.ess, "essence.warp", true);
        this.ess.getWarps().setWarp("market", new Location(this.world, 5, 64, 5));

        this.setPerWarpPermission(true);
        try {
            this.menus.open(player, MenuHolder.Type.WARPS, 0);
            assertFalse(this.holder(player).getEntries().contains("market"),
                    "a warp /warp would refuse is not listed");

            player.addAttachment(this.ess, "essence.warps.market", true);
            this.menus.open(player, MenuHolder.Type.WARPS, 0);
            assertTrue(this.holder(player).getEntries().contains("market"),
                    "the warp is listed once its own node is held");
        } finally {
            this.setPerWarpPermission(false);
        }
    }

    @Test
    public void clickingAWarpThePerWarpNodeRefusesIsRefusedWithTheCommandMessage() throws Exception {
        final PlayerMock player = this.player("Warpy");
        player.setOp(true);
        this.ess.getWarps().setWarp("market", new Location(this.world, 5, 64, 5));
        this.menus.open(player, MenuHolder.Type.WARP_DETAIL, 0, "market", null, MenuHolder.Type.WARPS);
        final MenuHolder detail = this.holder(player);
        final int slot = detail.getEntries().indexOf("teleport");
        assertTrue(slot >= 0, "an operator sees the teleport action");

        // The teleport node survives; the per-warp node is what closes the gate.
        player.setOp(false);
        player.addAttachment(this.ess, "essence.warp", true);
        this.setPerWarpPermission(true);
        try {
            this.server.dispatchCommand(player, "warp market");
            final String commandSays = player.nextMessage();
            assertNotNull(commandSays, "/warp refuses the warp the per-warp node does not cover");

            this.menus.handleClick(player, detail, slot, ClickType.LEFT);

            assertEquals(commandSays, player.nextMessage(),
                    "the screen answers with the command's own warpUsePermission line");
            assertNull(player.nextMessage(), "the refusal is sent once");
            assertSame(detail, this.holder(player), "the refused click leaves the menu open");
        } finally {
            this.setPerWarpPermission(false);
        }
    }

    @Test
    public void aWarpDetailOnlyShowsActionsTheCommandWouldAccept() {
        final PlayerMock player = this.player("Warpy");
        player.addAttachment(this.ess, "essence.warp", true);

        this.menus.open(player, MenuHolder.Type.WARP_DETAIL, 0, "market", null, MenuHolder.Type.WARPS);
        assertEquals(Arrays.asList("teleport"), this.holder(player).getEntries(),
                "only the action whose node is held is offered");

        player.addAttachment(this.ess, "essence.warpinfo", true);
        this.menus.open(player, MenuHolder.Type.WARP_DETAIL, 0, "market", null, MenuHolder.Type.WARPS);
        assertEquals(Arrays.asList("teleport", "info"), this.holder(player).getEntries(),
                "the info action appears with essence.warpinfo");
    }

    @Test
    public void aPlayerWithoutTheTpaNodeCannotOpenTheTeleportScreen() {
        final PlayerMock player = this.player("NoTpa");
        final PlayerMock other = this.player("Other");

        this.server.dispatchCommand(player, "tpa " + other.getName());
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/tpa refuses the player who lacks essence.tpa");

        this.menus.open(player, MenuHolder.Type.TELEPORT, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void aPlayerWithoutTheKitNodeCannotOpenTheKitsScreen() {
        final PlayerMock player = this.player("NoKit");

        this.server.dispatchCommand(player, "kit");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/kit refuses the player who lacks essence.kit");

        this.menus.open(player, MenuHolder.Type.KITS, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    /**
     * The requests row is drawn on the teleport screen only for a holder of {@code essence.tpaccept}, and the click
     * has to agree with the draw: a player who holds {@code essence.tpa} but not {@code essence.tpaccept} sees an
     * empty slot there, and pressing that slot answers with a permission denial for a row that was never drawn.
     */
    @Test
    public void theRequestsRowActsOnlyWhereItIsDrawn() {
        final PlayerMock player = this.player("TpaOnly");
        player.addAttachment(this.ess, "essence.tpa", true);

        this.menus.open(player, MenuHolder.Type.TELEPORT, 0);
        final MenuHolder teleport = this.holder(player);
        assertEquals(MenuHolder.Type.TELEPORT, teleport.getType(), "the teleport screen opens on essence.tpa alone");
        assertTrue(this.isFiller(teleport.getInventory().getItem(MenuHolder.SLOT_ACTION)),
                "no requests row is drawn for a player without essence.tpaccept");

        this.menus.handleClick(player, teleport, MenuHolder.SLOT_ACTION, ClickType.LEFT);

        assertEquals(Collections.emptyList(), this.drainMessages(player), "an empty slot answers nothing");
        assertEquals(MenuHolder.Type.TELEPORT, this.holder(player).getType(),
                "and the click leaves the screen it was made on");
    }

    @Test
    public void aPlayerWithoutTheTpacceptNodeCannotOpenTheRequestsScreen() {
        final PlayerMock player = this.player("NoAccept");

        this.server.dispatchCommand(player, "tpaccept");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/tpaccept refuses the player who lacks essence.tpaccept");

        this.menus.open(player, MenuHolder.Type.REQUESTS, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void anIncomingRequestIsListedAndDeniedThroughTheCommand() {
        final PlayerMock player = this.player("Target");
        final PlayerMock requester = this.player("Requester");
        player.addAttachment(this.ess, "essence.tpaccept", true);
        player.addAttachment(this.ess, "essence.tpdeny", true);
        final User target = this.ess.getUser(player);
        target.requestTeleport(this.ess.getUser(requester), false);

        this.menus.open(player, MenuHolder.Type.REQUESTS, 0);
        final MenuHolder requests = this.holder(player);
        final int slot = requests.getEntries().indexOf("in:" + requester.getName());
        assertTrue(slot >= 0, "the request waiting for this player is listed");

        this.menus.handleClick(player, requests, slot, ClickType.RIGHT);

        assertTrue(target.getPendingTpaKeys().isEmpty(), "the right click ran /tpdeny for that requester");
    }

    @Test
    public void anOutgoingRequestAppearsOnlyWithTheCancelNode() {
        final PlayerMock player = this.player("Requester");
        final PlayerMock other = this.player("Target");
        player.addAttachment(this.ess, "essence.tpaccept", true);
        this.ess.getUser(other).requestTeleport(this.ess.getUser(player), false);

        this.menus.open(player, MenuHolder.Type.REQUESTS, 0);
        assertFalse(this.holder(player).getEntries().contains("out:" + other.getName()),
                "a request this player may not cancel is not offered");

        player.addAttachment(this.ess, "essence.tpacancel", true);
        this.menus.open(player, MenuHolder.Type.REQUESTS, 0);
        final MenuHolder requests = this.holder(player);
        final int slot = requests.getEntries().indexOf("out:" + other.getName());
        assertTrue(slot >= 0, "the sent request is listed once it can be cancelled");

        this.menus.handleClick(player, requests, slot, ClickType.LEFT);

        assertTrue(this.ess.getUser(other).getPendingTpaKeys().isEmpty(),
                "the click ran /tpacancel for that target");
    }

    @Test
    public void aKitThePerKitNodeDoesNotCoverIsNotListed() throws Exception {
        final PlayerMock player = this.player("Kitty");
        player.addAttachment(this.ess, "essence.kit", true);
        this.ess.getKits().addKit("starter", Arrays.asList("stone 1"), 0);

        this.menus.open(player, MenuHolder.Type.KITS, 0);
        assertFalse(this.holder(player).getEntries().contains("starter"),
                "a kit /kit would refuse is not listed");

        player.addAttachment(this.ess, "essence.kits.starter", true);
        this.menus.open(player, MenuHolder.Type.KITS, 0);
        assertTrue(this.holder(player).getEntries().contains("starter"),
                "the kit is listed once its own node is held");
    }

    @Test
    public void aKitOpensItsDetailScreenOnRightClick() throws Exception {
        final PlayerMock player = this.player("Kitty");
        player.setOp(true);
        this.ess.getKits().addKit("starter", Arrays.asList("stone 1"), 0);
        this.menus.open(player, MenuHolder.Type.KITS, 0);
        final MenuHolder kits = this.holder(player);
        final int slot = kits.getEntries().indexOf("starter");
        assertTrue(slot >= 0, "an operator sees the kit");

        this.menus.handleClick(player, kits, slot, ClickType.RIGHT);

        final MenuHolder detail = this.holder(player);
        assertEquals(MenuHolder.Type.KIT_DETAIL, detail.getType());
        assertEquals("starter", detail.getTarget(), "the detail screen is about the clicked kit");
        assertEquals(Arrays.asList("claim", "preview", "reset", "delete"), detail.getEntries(),
                "an operator sees every action the kit commands offer");
    }

    @Test
    public void aKitDetailOnlyShowsActionsTheCommandWouldAccept() throws Exception {
        final PlayerMock player = this.player("Kitty");
        player.addAttachment(this.ess, "essence.kit", true);
        this.ess.getKits().addKit("starter", Arrays.asList("stone 1"), 0);

        this.menus.open(player, MenuHolder.Type.KIT_DETAIL, 0, "starter", null, MenuHolder.Type.KITS);
        assertTrue(this.holder(player).getEntries().isEmpty(),
                "claim also needs essence.kits.starter, which is not held yet");

        player.addAttachment(this.ess, "essence.kits.starter", true);
        this.menus.open(player, MenuHolder.Type.KIT_DETAIL, 0, "starter", null, MenuHolder.Type.KITS);
        assertEquals(Arrays.asList("claim"), this.holder(player).getEntries(),
                "the claim action appears with the per-kit node");

        player.addAttachment(this.ess, "essence.showkit", true);
        this.menus.open(player, MenuHolder.Type.KIT_DETAIL, 0, "starter", null, MenuHolder.Type.KITS);
        assertEquals(Arrays.asList("claim", "preview"), this.holder(player).getEntries(),
                "the preview action appears with essence.showkit");
    }

    @Test
    public void clickingAKitThePerKitNodeRefusesIsRefusedWithTheCommandMessage() throws Exception {
        final PlayerMock player = this.player("Kitty");
        player.setOp(true);
        this.ess.getKits().addKit("starter", Arrays.asList("stone 1"), 0);
        this.menus.open(player, MenuHolder.Type.KIT_DETAIL, 0, "starter", null, MenuHolder.Type.KITS);
        final MenuHolder detail = this.holder(player);
        final int slot = detail.getEntries().indexOf("claim");
        assertTrue(slot >= 0, "an operator sees the claim action");

        player.setOp(false);
        player.addAttachment(this.ess, "essence.kit", true);
        this.server.dispatchCommand(player, "kit starter");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/kit refuses the kit the per-kit node does not cover");

        this.menus.handleClick(player, detail, slot, ClickType.LEFT);

        assertEquals(commandSays, player.nextMessage(),
                "the screen answers with the command's own noKitPermission line");
        assertNull(player.nextMessage(), "the refusal is sent once");
        assertSame(detail, this.holder(player), "the refused click leaves the menu open");
    }

    @Test
    public void aKitDetailClaimRunsTheCommandTheScreenNames() throws Exception {
        final PlayerMock player = this.player("Kitty");
        player.setOp(true);
        this.ess.getKits().addKit("starter", Arrays.asList("stone 1"), 0);
        this.menus.open(player, MenuHolder.Type.KIT_DETAIL, 0, "starter", null, MenuHolder.Type.KITS);
        final MenuHolder detail = this.holder(player);

        this.menus.handleClick(player, detail, detail.getEntries().indexOf("claim"), ClickType.LEFT);

        assertTrue(player.getInventory().contains(Material.STONE),
                "the claim action ran /kit starter and handed out its items");
    }

    @Test
    public void aKitDetailDeleteRemovesTheKitThroughDelkit() throws Exception {
        final PlayerMock player = this.player("Kitty");
        player.setOp(true);
        this.ess.getKits().addKit("starter", Arrays.asList("stone 1"), 0);
        this.menus.open(player, MenuHolder.Type.KIT_DETAIL, 0, "starter", null, MenuHolder.Type.KITS);
        final MenuHolder detail = this.holder(player);
        final int slot = detail.getEntries().indexOf("delete");
        this.menus.handleClick(player, detail, slot, ClickType.LEFT);
        assertTrue(this.ess.getKits().getKitKeys().contains("starter"), "the first click only confirms");

        this.menus.handleClick(player, detail, slot, ClickType.LEFT);

        assertFalse(this.ess.getKits().getKitKeys().contains("starter"),
                "the confirmed delete ran /delkit starter");
    }

    @Test
    public void theKitsScreenOffersKitCreationOnlyWithItsNode() {
        final PlayerMock player = this.player("Kitty");
        player.addAttachment(this.ess, "essence.kit", true);
        this.menus.open(player, MenuHolder.Type.KITS, 0);
        assertTrue(this.isFiller(this.holder(player).getInventory().getItem(MenuHolder.SLOT_ACTION)),
                "no create button without essence.createkit");

        player.addAttachment(this.ess, "essence.createkit", true);
        this.menus.open(player, MenuHolder.Type.KITS, 0);
        final MenuHolder kits = this.holder(player);
        assertEquals(this.colored("&a&l" + this.guiMessage("action-kit-screen-create")),
                this.name(kits.getInventory().getItem(MenuHolder.SLOT_ACTION)),
                "the create button appears with essence.createkit");

        this.menus.handleClick(player, kits, MenuHolder.SLOT_ACTION, ClickType.LEFT);
        assertTrue(this.menus.handleChat(player, "pvp"), "the button asks for the kit name first");
        assertTrue(this.menus.handleChat(player, "60"), "then for its delay");
    }

    @Test
    public void aPlayerWithoutTheExpNodeCannotOpenTheExperienceScreen() {
        final PlayerMock player = this.player("NoExp");

        this.server.dispatchCommand(player, "exp");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/exp refuses the player who lacks essence.exp");

        this.menus.open(player, MenuHolder.Type.EXP, 0, player.getName(), null, MenuHolder.Type.MAIN);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void anExperienceScreenOffersOnlyTheSubCommandsItsNodesCover() {
        final PlayerMock player = this.player("Expy");
        player.addAttachment(this.ess, "essence.exp", true);

        this.menus.open(player, MenuHolder.Type.EXP, 0, player.getName(), null, MenuHolder.Type.MAIN);
        assertEquals(Arrays.asList("show"), this.holder(player).getEntries(),
                "only the show action is offered without a sub-command node");

        player.addAttachment(this.ess, "essence.exp.give", true);
        this.menus.open(player, MenuHolder.Type.EXP, 0, player.getName(), null, MenuHolder.Type.MAIN);
        assertEquals(Arrays.asList("show", "give"), this.holder(player).getEntries(),
                "the give action appears with essence.exp.give");
    }

    /**
     * /exp refuses a sub-command with noAccessSubCommand, which names the command it
     * would have run; the screen has to answer in the same words, not with a bare noPerm.
     */
    @Test
    public void anExperienceActionRefusesInTheSubCommandWordsTheCommandUses() {
        final PlayerMock player = this.player("Expy");
        player.setOp(true);
        this.menus.open(player, MenuHolder.Type.EXP, 0, player.getName(), null, MenuHolder.Type.MAIN);
        final MenuHolder exp = this.holder(player);
        final int slot = exp.getEntries().indexOf("give");
        assertTrue(slot >= 0, "an operator sees the give action");

        player.setOp(false);
        player.addAttachment(this.ess, "essence.exp", true);
        this.server.dispatchCommand(player, "exp give 10");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/exp give refuses without essence.exp.give");

        this.menus.handleClick(player, exp, slot, ClickType.LEFT);

        assertEquals(commandSays, player.nextMessage(),
                "the screen answers with the command's own noAccessSubCommand line");
        assertNull(player.nextMessage(), "the refusal is sent once");
        assertSame(exp, this.holder(player), "the refused click leaves the menu open");
    }

    /**
     * The experience screen's give, take and set rows have to send the sub-command the numbers belong to.
     * {@code Commandexp} reads {@code args[0]} as give|take|set|reset|show and refuses anything else with
     * its usage line, so a row that dispatched {@code /exp 30} told the player how the command works and
     * moved no experience at all.
     */
    @Test
    public void theExperienceScreenActsGiveTheirExperienceRatherThanTheirUsage() {
        final PlayerMock player = this.player("Expactor");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.exp", true);
        player.addAttachment(this.ess, "essence.exp.give", true);
        player.addAttachment(this.ess, "essence.exp.take", true);
        player.addAttachment(this.ess, "essence.exp.set", true);

        SetExpFix.setTotalExperience(player, 0);

        this.clickExperienceRow(player, "give", "30");
        assertEquals(30, SetExpFix.getTotalExperience(player), "the give row gave the 30 experience it asked for");

        this.clickExperienceRow(player, "take", "10");
        assertEquals(20, SetExpFix.getTotalExperience(player), "the take row took the 10 experience it asked for");

        this.clickExperienceRow(player, "set", "100");
        assertEquals(100, SetExpFix.getTotalExperience(player), "the set row set the experience it asked for");
    }

    /**
     * Opens the experience screen, clicks one row, checks it asks for the amount, and dispatches what the answer
     * produces. The page is opened again for each row because running one row's command closes the menu.
     */
    private void clickExperienceRow(final PlayerMock player, final String row, final String amount) {
        this.menus.open(player, MenuHolder.Type.EXP, 0, player.getName(), null, MenuHolder.Type.MAIN);
        final MenuHolder exp = this.holder(player);
        final int slot = exp.getEntries().indexOf(row);
        assertTrue(slot >= 0, "the screen offers the " + row + " row");
        this.menus.handleClick(player, exp, slot, ClickType.LEFT);
        assertTrue(this.menus.hasPendingSignInput(player), "the " + row + " row asks for the amount");
        assertTrue(this.menus.handleChat(player, amount), "the answer is taken by that prompt");
        // A finished prompt is dispatched on the next tick, which this class must not run; do what it would.
        this.menus.runCommand(player, GuiCommandRegistry.get("exp:" + row), player.getName(),
                Collections.singletonList(amount));
    }

    @Test
    public void aPlayerWithoutTheJailsNodeCannotOpenTheJailsScreen() {
        final PlayerMock player = this.player("NoJail");

        this.server.dispatchCommand(player, "jails");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/jails refuses the player who lacks essence.jails");

        this.menus.open(player, MenuHolder.Type.JAILS, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void aJailOpensItsDetailScreenAndTheConfirmedDeleteRunsDeljail() throws Exception {
        final PlayerMock player = this.player("Warder");
        player.setOp(true);
        this.ess.getJails().setJail("pits", new Location(this.world, 3, 64, 3));
        this.menus.open(player, MenuHolder.Type.JAILS, 0);
        final MenuHolder jails = this.holder(player);
        final int slot = jails.getEntries().indexOf("pits");
        assertTrue(slot >= 0, "a defined jail is listed");

        this.menus.handleClick(player, jails, slot, ClickType.LEFT);
        final MenuHolder detail = this.holder(player);
        assertEquals(MenuHolder.Type.JAIL_DETAIL, detail.getType());
        assertEquals(Arrays.asList("set", "delete"), detail.getEntries(),
                "an operator sees both jail actions");

        final int deleteSlot = detail.getEntries().indexOf("delete");
        this.menus.handleClick(player, detail, deleteSlot, ClickType.LEFT);
        assertTrue(this.ess.getJails().getList().contains("pits"), "the first click only confirms");
        this.menus.handleClick(player, detail, deleteSlot, ClickType.LEFT);

        assertFalse(this.ess.getJails().getList().contains("pits"), "the confirmed delete ran /deljail pits");
    }

    @Test
    public void aPlayerWithoutTheJailedPlayersNodeCannotOpenTheJailedScreen() {
        final PlayerMock player = this.player("NoJail");

        this.server.dispatchCommand(player, "jailedplayers");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/jailedplayers refuses the player who lacks essence.jailedplayers");

        this.menus.open(player, MenuHolder.Type.JAILED_PLAYERS, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void aJailedPlayerIsReleasedThroughTheTogglejailCommand() {
        final PlayerMock warden = this.player("Warden");
        warden.addAttachment(this.ess, "essence.jailedplayers", true);
        warden.addAttachment(this.ess, "essence.togglejail", true);
        final PlayerMock control = this.player("Control");
        final PlayerMock clicked = this.player("Clicked");
        final User controlUser = this.ess.getUser(control);
        final User clickedUser = this.ess.getUser(clicked);
        controlUser.setJailed(true);
        clickedUser.setJailed(true);

        this.server.dispatchCommand(warden, "togglejail " + control.getName());
        final boolean commandReleased = !controlUser.isJailed();

        this.menus.open(warden, MenuHolder.Type.JAILED_PLAYERS, 0);
        final MenuHolder holder = this.holder(warden);
        final int slot = holder.getEntries().indexOf(clicked.getName());
        assertTrue(slot >= 0, "the jailed player is listed");

        this.menus.handleClick(warden, holder, slot, ClickType.LEFT);

        assertEquals(commandReleased, !clickedUser.isJailed(),
                "the click left the player exactly as /togglejail " + clicked.getName() + " would");
    }

    @Test
    public void theSettingsScreenOffersOnlyTheTogglesTheViewerMayRun() {
        final PlayerMock player = this.player("Toggler");
        player.addAttachment(this.ess, "essence.paytoggle", true);
        player.addAttachment(this.ess, "essence.msgtoggle", true);

        this.menus.open(player, MenuHolder.Type.SETTINGS, 0, player.getName(), null, MenuHolder.Type.MAIN);

        assertEquals(Arrays.asList("paytoggle", "msgtoggle"), this.holder(player).getEntries(),
                "the settings screen lists the toggles whose nodes the viewer holds");
    }

    @Test
    public void aSettingClickRunsItsToggleCommand() {
        final PlayerMock player = this.player("Toggler");
        player.addAttachment(this.ess, "essence.paytoggle", true);
        final PlayerMock expected = this.player("Expected");
        expected.addAttachment(this.ess, "essence.paytoggle", true);
        this.server.dispatchCommand(expected, "paytoggle");
        final String commandSays = expected.nextMessage();
        assertNotNull(commandSays, "/paytoggle answers the player who may run it");

        this.menus.open(player, MenuHolder.Type.SETTINGS, 0, player.getName(), null, MenuHolder.Type.MAIN);
        final MenuHolder holder = this.holder(player);
        this.menus.handleClick(player, holder, holder.getEntries().indexOf("paytoggle"), ClickType.LEFT);

        assertEquals(this.colored(commandSays), this.colored(player.nextMessage()),
                "the click runs /paytoggle, which answers in its own words");
    }

    @Test
    public void aStaleSettingClickRefusesInTheCommandsOwnWords() {
        final PlayerMock player = this.player("Lapsed");
        final PlayerMock refused = this.player("Refused");
        this.server.dispatchCommand(refused, "paytoggle");
        final String commandSays = refused.nextMessage();
        assertNotNull(commandSays, "/paytoggle refuses the player who lacks essence.paytoggle");

        final org.bukkit.permissions.PermissionAttachment attachment =
                player.addAttachment(this.ess, "essence.paytoggle", true);
        this.menus.open(player, MenuHolder.Type.SETTINGS, 0, player.getName(), null, MenuHolder.Type.MAIN);
        final MenuHolder holder = this.holder(player);
        attachment.remove();

        this.menus.handleClick(player, holder, holder.getEntries().indexOf("paytoggle"), ClickType.LEFT);

        assertEquals(commandSays, player.nextMessage(),
                "a toggle whose node went away refuses with the command's noPerm line");
    }

    @Test
    public void aPlayerWithoutTheWarnNodeCannotOpenTheWarningsDetailScreen() {
        final PlayerMock player = this.player("NoWarn");
        this.ess.getWarnings().add("Warned", "Console", "spam");

        this.server.dispatchCommand(player, "warn Warned look at this");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/warn refuses the player who lacks essence.warn");

        this.menus.open(player, MenuHolder.Type.WARNINGS_DETAIL, 0, "Warned", null, MenuHolder.Type.WARNINGS);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void aWarningsDetailListsEachWarningAndClearsThroughTheCommand() {
        final PlayerMock player = this.player("Warden");
        player.setOp(true);
        this.ess.getWarnings().clear("warned");
        this.ess.getWarnings().add("warned", "Console", "spam");
        this.ess.getWarnings().add("warned", "Console", "again");

        this.menus.open(player, MenuHolder.Type.WARNINGS_DETAIL, 0, "warned", null, MenuHolder.Type.WARNINGS);
        final MenuHolder detail = this.holder(player);
        assertEquals(Arrays.asList("w0", "w1", "add", "list", "clear"), detail.getEntries(),
                "each warning the player carries is listed, then every action the commands offer");

        final int clearSlot = detail.getEntries().indexOf("clear");
        this.menus.handleClick(player, detail, clearSlot, ClickType.LEFT);
        assertFalse(this.ess.getWarnings().get("warned").isEmpty(), "the first click only confirms");
        this.menus.handleClick(player, detail, clearSlot, ClickType.LEFT);

        assertTrue(this.ess.getWarnings().get("warned").isEmpty(),
                "the confirmed clear ran /warn clear warned");
    }

    /**
     * The warnings list names every warned player and how many warnings each carries, which is what
     * {@code /warn list} shows. It was the one screen in its family with no node: {@code essence.gui.use}
     * defaults to true, so any player on the server could read who staff had warned, while the page's own
     * detail screen and the moderation tab that opens it both require {@code essence.warn}.
     */
    @Test
    public void aPlayerWithoutTheWarnNodeIsNotShownWhoWasWarned() {
        final PlayerMock player = this.player("Nosit");
        this.ess.getWarnings().clear("Warned");
        this.ess.getWarnings().add("Warned", "Console", "spam");

        this.server.dispatchCommand(player, "warn Warned");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/warn refuses the player who lacks essence.warn");

        this.menus.open(player, MenuHolder.Type.WARNINGS, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the list refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");

        this.menus.openMain(player);

        assertFalse(this.holder(player).getEntries().contains("warnings"),
                "the main menu offers no way into a list the player may not read");
    }

    @Test
    public void aPlayerWithoutTheMuteNodeCannotOpenTheMutesScreen() {
        final PlayerMock player = this.player("NoMute");

        this.server.dispatchCommand(player, "mute Someone");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/mute refuses the player who lacks essence.mute");

        this.menus.open(player, MenuHolder.Type.MUTES, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void aMutedPlayerIsUnmutedThroughTheMuteCommand() {
        final PlayerMock warden = this.player("Warden");
        warden.addAttachment(this.ess, "essence.mute", true);
        final PlayerMock control = this.player("Control");
        final PlayerMock clicked = this.player("Clicked");
        final User controlUser = this.ess.getUser(control);
        final User clickedUser = this.ess.getUser(clicked);
        controlUser.setMuted(true);
        clickedUser.setMuted(true);

        this.server.dispatchCommand(warden, "mute " + control.getName());
        final boolean commandLifted = !controlUser.isMuted();

        this.menus.open(warden, MenuHolder.Type.MUTES, 0);
        final MenuHolder holder = this.holder(warden);
        final int slot = holder.getEntries().indexOf(clicked.getName());
        assertTrue(slot >= 0, "the muted player is listed");

        this.menus.handleClick(warden, holder, slot, ClickType.LEFT);

        assertEquals(commandLifted, !clickedUser.isMuted(),
                "the click left the player exactly as /mute " + clicked.getName() + " would");
    }

    /**
     * {@code /unmute} is a Bukkit alias of {@code /mute}, so the command the player page's Unmute row
     * dispatches is authorized on {@code essence.mute}; plugin.yml declares no {@code essence.unmute} at all.
     * The row's gate invented that node, so a moderator holding {@code essence.mute} was offered Mute and
     * never Unmute, and could only lift a mute through the toggle whose label reads as muting.
     */
    @Test
    public void thePlayerPageOffersUnmuteToTheNodeItsCommandReads() {
        final PlayerMock staff = this.player("Unmuter");
        final PlayerMock target = this.player("Unmutee");
        staff.addAttachment(this.ess, "essence.gui.use", true);
        staff.addAttachment(this.ess, "essence.mute", true);
        final User muted = this.ess.getUser(target);
        muted.setMuted(true);

        this.menus.openPlayerDetail(staff, target.getName(), MenuHolder.Type.MAIN);
        assertTrue(this.holder(staff).getEntries().contains("unmute"),
                "essence.mute is the node /unmute checks, so its holder is offered the row");

        this.menus.runCommand(staff, GuiCommandRegistry.get("player:unmute"), target.getName(),
                Collections.<String>emptyList());

        assertFalse(muted.isMuted(), "the click ran /unmute " + target.getName());
    }

    @Test
    public void aPlayerWithoutTheMailNodeCannotOpenTheMailScreen() {
        final PlayerMock player = this.player("NoMail");
        player.addAttachment(this.ess, "essence.mail", false);

        this.server.dispatchCommand(player, "mail read");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/mail refuses the player who lacks essence.mail");

        this.menus.open(player, MenuHolder.Type.MAIL, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void anInboxListsEveryMessageAndOpensOne() {
        final PlayerMock player = this.mailPlayer("Mailed");
        this.mail(this.ess.getUser(player), "first message", "second message");

        this.menus.open(player, MenuHolder.Type.MAIL, 0);
        final MenuHolder inbox = this.holder(player);
        assertEquals(Arrays.asList("m1", "m2"), inbox.getEntries(), "one row per stored message");
        assertTrue(this.loreOf(inbox, "m1").contains("Unread"), "an unread message says so");

        final int slot = inbox.getEntries().indexOf("m1");
        this.menus.handleClick(player, inbox, slot, ClickType.LEFT);

        final MenuHolder detail = this.holder(player);
        assertEquals("m1", detail.getTarget(), "the page is the message that was clicked");
        assertEquals(Arrays.asList("message", "read", "delete", "clear"), detail.getEntries(),
                "the message itself, then every action /mail offers");
        final String body = this.loreOf(detail, "message");
        assertTrue(body.contains("first message"), "the message's own text is on the page: " + body);
        assertFalse(body.contains("second message"), "and only that message's text: " + body);
    }

    @Test
    public void aMessageIsDeletedThroughTheMailCommand() {
        final PlayerMock warden = this.mailPlayer("Mailer");
        final PlayerMock control = this.mailPlayer("Control");
        this.mail(this.ess.getUser(warden), "first message", "second message");
        this.mail(this.ess.getUser(control), "first message", "second message");

        this.server.dispatchCommand(control, "mail clear 1");
        final List<String> leftByCommand = this.mailTexts(this.ess.getUser(control));

        this.menus.open(warden, MenuHolder.Type.MAIL, 0);
        final MenuHolder inbox = this.holder(warden);
        this.menus.handleClick(warden, inbox, inbox.getEntries().indexOf("m1"), ClickType.LEFT);
        final MenuHolder detail = this.holder(warden);
        final int deleteSlot = detail.getEntries().indexOf("delete");
        this.menus.handleClick(warden, detail, deleteSlot, ClickType.LEFT);
        assertEquals(2, this.mailTexts(this.ess.getUser(warden)).size(), "the first click only confirms");
        this.menus.handleClick(warden, detail, deleteSlot, ClickType.LEFT);

        assertEquals(leftByCommand, this.mailTexts(this.ess.getUser(warden)),
                "the click left the inbox exactly as /mail clear 1 would");
    }

    @Test
    public void anEmptyInboxOpensWithNoRows() {
        final PlayerMock player = this.mailPlayer("Empty");

        this.menus.open(player, MenuHolder.Type.MAIL, 0);

        assertTrue(this.holder(player).getEntries().isEmpty(), "an inbox holding nothing lists no rows");
    }

    @Test
    public void aMessageClearedWhileItsPageWasOpenMeetsTheCommandsOwnRefusal() {
        final PlayerMock player = this.mailPlayer("Stale");
        final User user = this.ess.getUser(player);
        this.mail(user, "only message");
        this.menus.open(player, MenuHolder.Type.MAIL, 0);
        final MenuHolder inbox = this.holder(player);
        this.menus.handleClick(player, inbox, inbox.getEntries().indexOf("m1"), ClickType.LEFT);
        final MenuHolder detail = this.holder(player);
        user.setMailList(null);

        this.server.dispatchCommand(player, "mail clear 1");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/mail clear on an empty inbox answers");

        this.menus.handleClick(player, detail, detail.getEntries().indexOf("delete"), ClickType.LEFT);
        this.menus.handleClick(player, detail, detail.getEntries().indexOf("delete"), ClickType.LEFT);

        assertEquals(commandSays, player.nextMessage(),
                "a row whose message went away says what the command says");
    }

    @Test
    public void aLongMessageIsCutShortInTheInboxAndWholeInTheDetail() {
        final PlayerMock player = this.mailPlayer("Longmail");
        final StringBuilder text = new StringBuilder();
        for (int word = 0; word < 60; word++) {
            text.append(word == 0 ? "start" : " word").append(word);
        }
        text.append(" tail");
        this.mail(this.ess.getUser(player), text.toString());

        this.menus.open(player, MenuHolder.Type.MAIL, 0);
        final MenuHolder inbox = this.holder(player);
        final String row = ChatColor.stripColor(this.name(inbox.getInventory().getItem(0)));
        assertTrue(row.endsWith("..."), "a message too long for a row is cut short: " + row);
        assertTrue(row.length() <= 36, "and stays the width of a row: " + row);

        this.menus.handleClick(player, inbox, 0, ClickType.LEFT);
        final MenuHolder detail = this.holder(player);
        final List<String> lore = detail.getInventory().getItem(0).getItemMeta().getLore();
        assertNotNull(lore, "the message page carries the text");
        assertTrue(lore.size() > 3, "a long message takes more than one line: " + lore.size());
        assertTrue(String.join(" ", lore).contains("tail"),
                "and the end of the message is on the page, not cut off with the row");
    }

    @Test
    public void everyScreenHasATitleKey() {
        for (final MenuHolder.Type type : MenuHolder.Type.values()) {
            final String key = "titles." + type.name().toLowerCase(Locale.ROOT).replace('_', '-');
            assertNotNull(this.ess.getGuiConfig().getConfig().getString(key, null),
                    "gui.yml names a title for " + type + " instead of falling back to the bare header");
        }
    }

    @Test
    public void aPlayerWithoutTheBanNodeCannotOpenTheBansScreen() {
        final PlayerMock player = this.player("NoBan");
        this.server.getBanList(org.bukkit.BanList.Type.NAME).addBan("Griefer", "spam", (Date) null, "Console");

        this.server.dispatchCommand(player, "ban Someone spam");
        final String commandSays = player.nextMessage();
        assertNotNull(commandSays, "/ban refuses the player who lacks essence.ban");

        this.menus.open(player, MenuHolder.Type.BANS, 0);

        assertEquals(commandSays, player.nextMessage(),
                "the screen refuses with the command's own noPerm line");
        assertFalse(this.isMenuOpen(player), "a refused screen opens nothing");
    }

    @Test
    public void aBannedNameIsListedAndUnbannedThroughTheCommand() {
        final PlayerMock warden = this.player("Warden");
        warden.setOp(true);
        this.server.getBanList(org.bukkit.BanList.Type.NAME).addBan("Griefer", "spam", (Date) null, "Console");

        this.menus.open(warden, MenuHolder.Type.BANS, 0);
        final MenuHolder bans = this.holder(warden);
        final int slot = bans.getEntries().indexOf("Griefer");
        assertTrue(slot >= 0, "the banned name is listed");

        this.menus.handleClick(warden, bans, slot, ClickType.LEFT);

        assertFalse(this.server.getBanList(org.bukkit.BanList.Type.NAME).isBanned("Griefer"),
                "the click ran /unban Griefer");
    }

    /** {@code /setjail <jailname>} names the cell to create: the row must ask for it. */
    @Test
    public void theSetjailRowNamesTheCellItCreates() throws Exception {
        final PlayerMock player = this.player("Jailmaker");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.setjail", true);
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("setjail");
        assertNotNull(action, "the moderation list offers /setjail");
        this.menus.runCommand(player, action, null, Collections.singletonList("cell"));

        assertEquals(Collections.singletonList("cell"), new ArrayList<>(this.ess.getJails().getList()),
                "/setjail needs a name, so a bare row answered with its usage line: ");
    }

    /** {@code /deljail <jailname>} needs the cell to delete. */
    @Test
    public void theDeljailRowNamesTheCellItDeletes() throws Exception {
        final PlayerMock player = this.player("Jailbreaker");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.deljail", true);
        this.ess.getJails().setJail("cell", new Location(this.world, 4, 64, 4));
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("deljail");
        assertNotNull(action, "the moderation list offers /deljail");
        this.menus.runCommand(player, action, null, Collections.singletonList("cell"));

        assertTrue(this.ess.getJails().getList().isEmpty(),
                "/deljail needs a name, so the click left the cell in place: " + this.drainMessages(player));
    }

    /** {@code /setwarp <warp>} needs the name to store the warp under. */
    @Test
    public void theSetwarpRowNamesTheWarpItCreates() {
        final PlayerMock player = this.player("Warpmaker");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.setwarp", true);
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("setwarp");
        assertNotNull(action, "the teleport list offers /setwarp");
        this.menus.runCommand(player, action, null, Collections.singletonList("shop"));

        assertTrue(this.ess.getWarps().isWarp("shop"),
                "/setwarp needs a name, so a bare row answered with its usage line: " + this.drainMessages(player));
    }

    /** {@code /settpr <world> <centre|minrange|maxrange> [value]} needs its world and its setting. */
    @Test
    public void theSettprRowNamesTheWorldItConfigures() {
        final PlayerMock player = this.player("Tprsetter");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.settpr", true);
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("settpr");
        assertNotNull(action, "the teleport list offers /settpr");
        this.menus.runCommand(player, action, null, Arrays.asList(this.world.getName(), "minrange", "32"));

        assertEquals(32.0D, this.ess.getRandomTeleport().getMinRange(this.world.getName()), 0.001D,
                "/settpr needs a world and a setting, so the click answered with its usage line: "
                        + this.drainMessages(player));
    }

    /** {@code /sell} needs what to sell: a bare row sells nothing. */
    @Test
    public void theSellRowSellsTheHandItIsAskedFor() {
        final PlayerMock player = this.player("Seller");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.sell", true);
        player.addAttachment(this.ess, "essence.sell.hand", true);
        player.getInventory().setItemInMainHand(new ItemStack(Material.STONE, 2));
        this.ess.getWorth().setPrice(this.ess, new ItemStack(Material.STONE), 3);
        this.setBalance(this.ess.getUser(player), "0");
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("sell");
        assertNotNull(action, "the economy list offers /sell");
        this.menus.runCommand(player, action, null, Collections.singletonList("hand"));

        assertEquals(0, this.ess.getUser(player).getMoney().compareTo(new BigDecimal("6")),
                "/sell needs what to sell, so a bare row sold nothing: " + this.drainMessages(player));
    }

    /** {@code /firework fire} launches the rocket in hand: the row must name that action. */
    @Test
    public void theFireworkRowLaunchesTheRocketItIsAskedFor() {
        final PlayerMock player = this.player("Pyro");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.firework", true);
        player.addAttachment(this.ess, "essence.firework.fire", true);
        player.getInventory().setItemInMainHand(new ItemStack(Material.FIREWORK_ROCKET, 1));
        player.teleport(new Location(this.world, 4, 65, 4));
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("firework");
        assertNotNull(action, "the items list offers /firework");
        this.menus.runCommand(player, action, null, Collections.singletonList("fire"));

        assertEquals(1, this.world.getEntitiesByClass(Firework.class).size(),
                "/firework needs an action, so a bare row answered with its usage line: "
                        + this.drainMessages(player));
    }

    /** {@code /exp} reads give|take|set|reset|show first, so the utilities row must send one. */
    @Test
    public void theExpRowGivesExperienceInsteadOfAnsweringWithTheUsageLine() {
        final PlayerMock player = this.player("Exprow");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.exp", true);
        player.addAttachment(this.ess, "essence.exp.give", true);
        final int before = SetExpFix.getTotalExperience(player);
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("exp");
        assertNotNull(action, "the utilities list offers /exp");
        this.menus.runCommand(player, action, null, Collections.singletonList("100"));

        assertEquals(before + 100, SetExpFix.getTotalExperience(player),
                "the click changed no experience, so /exp answered with its usage line: "
                        + this.drainMessages(player));
    }

    /**
     * The utilities Exp row hard-codes the {@code give} sub-command, and {@code /exp give <amount>} is allowed
     * only to {@code essence.exp.give}. A player holding {@code essence.exp} alone was offered the row and the
     * click answered "no access to this sub-command".
     */
    @Test
    public void theExpRowIsOfferedOnlyWithTheNodeItsSubCommandNeeds() {
        final PlayerMock player = this.player("Exputility");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.exp", true);

        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.UTILITIES,
                MenuHolder.Type.CATEGORIES);
        assertFalse(this.holder(player).getEntries().contains("exp"),
                "/exp give reads essence.exp.give, so the row offers a click it refuses");

        player.addAttachment(this.ess, "essence.exp.give", true);
        this.menus.open(player, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.UTILITIES,
                MenuHolder.Type.CATEGORIES);
        assertTrue(this.holder(player).getEntries().contains("exp"),
                "the row appears once the sub-command it sends is permitted");
    }

    /** The same action on a player's page must name the sub-command and the player. */
    @Test
    public void thePlayerScreensExpRowGivesThemExperience() {
        final PlayerMock staff = this.player("Expstaff");
        final PlayerMock target = this.player("Exptarget");
        staff.addAttachment(this.ess, "essence.gui.use", true);
        staff.addAttachment(this.ess, "essence.exp", true);
        staff.addAttachment(this.ess, "essence.exp.give", true);
        staff.addAttachment(this.ess, "essence.exp.give.others", true);
        final int before = SetExpFix.getTotalExperience(target);
        this.menus.openMain(staff);

        final GuiCommand action = GuiCommandRegistry.get("player:exp");
        assertNotNull(action, "the player screen offers an exp row");
        this.menus.runCommand(staff, action, target.getName(), Collections.singletonList("100"));

        assertEquals(before + 100, SetExpFix.getTotalExperience(target),
                "the click changed no experience: " + this.drainMessages(staff));
    }

    /**
     * The player page's exp row sends {@code /exp give <player> <amount>}, which the command allows only to
     * {@code essence.exp.give.others}. The menu derived {@code essence.exp.others} from the base command instead,
     * so a viewer allowed to look at another player's experience but not to change it was offered a row whose
     * click the command answered with its refusal.
     */
    @Test
    public void thePlayerPageHidesTheExpRowUntilTheNodeItsCommandReadsIsHeld() {
        final PlayerMock staff = this.player("Expviewer");
        final PlayerMock target = this.player("Expsubject");
        staff.addAttachment(this.ess, "essence.gui.use", true);
        staff.addAttachment(this.ess, "essence.exp", true);
        staff.addAttachment(this.ess, "essence.exp.others", true);

        this.menus.openPlayerDetail(staff, target.getName(), MenuHolder.Type.PLAYERS);
        assertFalse(this.holder(staff).getEntries().contains("exp"),
                "/exp give <player> reads essence.exp.give.others, so the row offers a click it refuses");

        staff.addAttachment(this.ess, "essence.exp.give", true);
        staff.addAttachment(this.ess, "essence.exp.give.others", true);
        this.menus.openPlayerDetail(staff, target.getName(), MenuHolder.Type.PLAYERS);
        assertTrue(this.holder(staff).getEntries().contains("exp"),
                "the row appears once the command accepts the click it offers");
    }

    /**
     * The exp row's guard names the sub-command, not the others grant: {@code /exp give <player> <amount>} reads
     * {@code essence.exp.give.others} ({@code Commandexp.java}, the {@code hasOtherPermission} check), while the
     * {@code NODES} table mapped {@code player:exp} to {@code essence.exp.give}. A moderator holding the sub-command
     * but not the others grant was shown a row whose click the command answers with a refusal.
     */
    @Test
    public void thePlayerPageExpRowNeedsTheOthersGrantItsCommandReads() {
        final PlayerMock staff = this.player("ExpGiveOnly");
        final PlayerMock target = this.player("Expsubject");
        staff.addAttachment(this.ess, "essence.gui.use", true);
        staff.addAttachment(this.ess, "essence.exp", true);
        staff.addAttachment(this.ess, "essence.exp.give", true);

        this.menus.openPlayerDetail(staff, target.getName(), MenuHolder.Type.PLAYERS);
        assertFalse(this.holder(staff).getEntries().contains("exp"),
                "/exp give <player> <amount> reads essence.exp.give.others, so a viewer holding only .give is offered "
                        + "a click the command refuses");

        staff.addAttachment(this.ess, "essence.exp.give.others", true);
        this.menus.openPlayerDetail(staff, target.getName(), MenuHolder.Type.PLAYERS);
        assertTrue(this.holder(staff).getEntries().contains("exp"),
                "the row appears once the grant the command reads is held, so the absence above is the guard and not "
                        + "an empty page: nothing but the others grant changed between the two reads");
    }

    /** {@code /itemlore} reads add|set|clear first. */
    @Test
    public void theItemloreRowAddsTheLineItAsksFor() {
        final PlayerMock player = this.player("Lorist");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.itemlore", true);
        player.getInventory().setItemInMainHand(new ItemStack(Material.STONE, 1));
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("itemlore");
        assertNotNull(action, "the items list offers /itemlore");
        this.menus.runCommand(player, action, null, Collections.singletonList("sharp"));

        final ItemStack held = player.getInventory().getItemInMainHand();
        assertNotNull(held.getItemMeta(), "the held stone kept its meta");
        assertNotNull(held.getItemMeta().getLore(),
                "/itemlore bare text is not a shape it reads, so the click added no lore: "
                        + this.drainMessages(player));
        assertTrue(held.getItemMeta().getLore().contains("sharp"),
                "the line typed is the line added: " + held.getItemMeta().getLore());
    }

    /** {@code /delhome} needs the home to delete. */
    @Test
    public void theDelhomeRowDeletesTheHomeItAsksFor() {
        final PlayerMock player = this.player("Homeless");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.delhome", true);
        final User user = this.ess.getUser(player);
        user.setHome("base", new Location(this.world, 1, 64, 1));
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("delhome");
        assertNotNull(action, "the teleport list offers /delhome");
        this.menus.runCommand(player, action, null, Collections.singletonList("base"));

        assertFalse(user.getHomes().contains("base"),
                "the home survived the click, so /delhome answered with its usage line: "
                        + this.drainMessages(player));
    }

    /** {@code /delwarp} needs the warp to delete. */
    @Test
    public void theDelwarpRowDeletesTheWarpItAsksFor() throws Exception {
        final PlayerMock player = this.player("Warpless");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.delwarp", true);
        this.ess.getWarps().setWarp("shop", new Location(this.world, 2, 64, 2));
        this.menus.openMain(player);

        final GuiCommand action = GuiCommandRegistry.get("delwarp");
        assertNotNull(action, "the teleport list offers /delwarp");
        this.menus.runCommand(player, action, null, Collections.singletonList("shop"));

        assertFalse(this.ess.getWarps().isWarp("shop"),
                "the warp survived the click, so /delwarp answered with its usage line: "
                        + this.drainMessages(player));
    }

    /**
     * The player screen's jail row must jail the player into a cell it asks for. {@code /setjail <name>}
     * names the cell to create at the staff member's feet, so the row that jails is {@code /togglejail}:
     * a "setjail" row on a player's page makes a cell called after that player and jails nobody.
     */
    @Test
    public void thePlayerScreensJailRowJailsThemIntoTheCellItAsksFor() throws Exception {
        final PlayerMock warden = this.player("Cellwarden");
        final PlayerMock target = this.player("Cellmate");
        warden.addAttachment(this.ess, "essence.gui.use", true);
        warden.addAttachment(this.ess, "essence.togglejail", true);
        this.ess.getJails().setJail("cell", new Location(this.world, 8, 64, 8));
        this.menus.openMain(warden);

        final GuiCommand action = GuiCommandRegistry.get("player:jail");
        assertNotNull(action, "the player screen offers a row that jails the player into a cell it asks for");
        this.menus.runCommand(warden, action, target.getName(), Collections.singletonList("cell"));

        assertEquals("togglejail", action.getCommand(),
                "the row jails: /setjail names the cell to create at your feet and jails nobody");
        assertEquals(Arrays.asList("{player}", "<jail>"), action.getArguments(),
                "/togglejail reads <player> <jailname>, so the page's player comes first and the cell after it");
        assertEquals(Collections.singletonList("cell"), new ArrayList<>(this.ess.getJails().getList()),
                "the click created a cell: the only jail after it is the one the row named");
    }

    /**
     * A chat row must say exactly what was typed. {@code /x} takes the words themselves, so a row that
     * dispatches {@code /x chat <text>} chats its own label in front of the message.
     */
    @Test
    public void theChatRowSaysExactlyWhatWasTyped() {
        final PlayerMock player = this.player("Xtalker");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.x", true);
        this.menus.openMain(player);
        this.chats.clear();

        final GuiCommand action = GuiCommandRegistry.get("x chat");
        assertNotNull(action, "the moderation list offers /x chat");
        this.menus.runCommand(player, action, null, Collections.singletonList("hello there"));

        assertEquals(Collections.singletonList("hello there"), this.chats,
                "the row chatted its own label in front of the words: " + this.chats);
    }

    /** The forced chat row sends the mode word as a prefix, not as part of the sentence. */
    @Test
    public void theForcedChatRowSaysTheMessageWithoutTheModeWord() {
        final PlayerMock player = this.player("Xforcers");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.x", true);
        this.menus.openMain(player);
        this.chats.clear();

        final GuiCommand action = GuiCommandRegistry.get("x forced chat");
        assertNotNull(action, "the moderation list offers the forced chat row");
        this.menus.runCommand(player, action, null, Collections.singletonList("hello there"));

        assertEquals(Collections.singletonList("hello there"), this.chats,
                "the row chatted its own label in front of the words: " + this.chats);
    }

    /**
     * Asserts the page holds one item per entry of that page starting at slot 0, and filler over
     * every entry slot the page does not use.
     */
    private void setBalance(final User user, final String amount) {
        try {
            user.setMoney(new BigDecimal(amount));
        } catch (final MaxMoneyException ex) {
            throw new AssertionError("the test balance is inside the configured range", ex);
        }
    }

    /** A balance as the menus print it, through the same formatter the command uses. */
    private String money(final String amount) {
        return NumberUtil.displayCurrency(new BigDecimal(amount), this.ess);
    }

    /** A player who may use the mail command. */
    private PlayerMock mailPlayer(final String name) {
        final PlayerMock player = this.player(name);
        player.addAttachment(this.ess, "essence.mail", true);
        return player;
    }

    /** Puts messages in a player's inbox the way the service does, oldest first. */
    private void mail(final User user, final String... texts) {
        final ArrayList<MailMessage> messages = new ArrayList<>();
        for (final String text : texts) {
            messages.add(new MailMessage(false, false, "Console", null, System.currentTimeMillis(), 0L, text));
        }
        user.setMailList(messages);
    }

    /** What is left in an inbox, as text. */
    private List<String> mailTexts(final User user) {
        final List<String> texts = new ArrayList<>();
        final ArrayList<MailMessage> messages = user.getMailMessages();
        if (messages != null) {
            for (final MailMessage message : messages) {
                texts.add(message.getMessage());
            }
        }
        return texts;
    }

    /** The lore of one page entry, joined into one string. */
    private String loreOf(final MenuHolder holder, final String entry) {
        final int slot = holder.getEntries().indexOf(entry);
        assertTrue(slot >= 0, "the page lists " + entry);
        final ItemStack stack = holder.getInventory().getItem(slot);
        assertNotNull(stack, "the entry has an item");
        final List<String> lore = stack.getItemMeta() == null ? null : stack.getItemMeta().getLore();
        assertNotNull(lore, "the entry has lore");
        final StringBuilder text = new StringBuilder();
        for (final String line : lore) {
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(line);
        }
        return text.toString();
    }

    private List<String> drainMessages(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return messages;
    }

    private String lastMessage(final PlayerMock player) {
        final List<String> messages = this.drainMessages(player);
        assertFalse(messages.isEmpty(), "the player was sent a message");
        return messages.get(messages.size() - 1);
    }

    private void assertPageLayout(final MenuHolder holder) {
        final Inventory top = holder.getInventory();
        final int start = holder.getPage() * MenuHolder.PAGE_SIZE;
        final int onPage = Math.max(0, Math.min(MenuHolder.PAGE_SIZE, holder.getEntries().size() - start));
        for (int slot = 0; slot < MenuHolder.PAGE_SIZE; slot++) {
            if (slot < onPage) {
                assertFalse(this.isFiller(top.getItem(slot)), "slot " + slot + " holds an entry");
            } else {
                assertTrue(this.isFiller(top.getItem(slot)), "slot " + slot + " is past the entries on this page");
            }
        }
        assertEquals(onPage, this.renderedEntries(holder).size(), "the page renders one item per entry");
    }

    /** The entry names a page actually rendered, in slot order. */
    private List<String> renderedEntries(final MenuHolder holder) {
        final Inventory top = holder.getInventory();
        final int start = holder.getPage() * MenuHolder.PAGE_SIZE;
        final String commandPrefix = this.colored("&e&l/");
        final String entryPrefix = this.colored("&e&l");
        final List<String> rendered = new ArrayList<>();
        for (int slot = 0; slot < MenuHolder.PAGE_SIZE && start + slot < holder.getEntries().size(); slot++) {
            final String name = this.name(top.getItem(slot));
            if (name.startsWith(commandPrefix)) {
                rendered.add(name.substring(commandPrefix.length()));
            } else {
                rendered.add(name.replace(entryPrefix, ""));
            }
        }
        return rendered;
    }

    private MenuHolder holder(final PlayerMock player) {
        assertTrue(this.isMenuOpen(player), "an Essence menu is open for " + player.getName());
        return (MenuHolder) player.getOpenInventory().getTopInventory().getHolder();
    }

    /** MockBukkit leaves a view with no top inventory behind after a close, so both levels are checked. */
    private boolean isMenuOpen(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        return view != null && view.getTopInventory() != null
                && view.getTopInventory().getHolder() instanceof MenuHolder;
    }

    private boolean isFiller(final ItemStack stack) {
        return stack != null && this.filler().equals(stack.getType()) && " ".equals(this.name(stack));
    }

    private Material filler() {
        return Material.matchMaterial(this.ess.getGuiConfig().getConfig().getString("items.filler", "STONE"));
    }

    private String guiMessage(final String key) {
        return this.ess.getGuiConfig().getConfig().getString("messages." + key, "");
    }

    /** Settings reads this key on every call, so the gate can be flipped for one case. */
    private void setWorldHomePermissions(final boolean value) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("world-home-permissions", value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field", ex);
        }
    }

    private void setPerWarpPermission(final boolean value) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("per-warp-permission", value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field", ex);
        }
    }

    @Test
    public void everyMenuLabelIsShippedInGuiYmlWithTodaysText() {
        for (final String[] entry : MOVED_LABEL_DEFAULTS) {
            assertEquals(entry[1], this.ess.getGuiConfig().getConfig().getString(entry[0], null),
                    entry[0] + " must ship with the text a server reads today");
        }
    }

    @Test
    public void mainAndCategoryLabelsFollowGuiYml() {
        final PlayerMock player = this.player("Labeler");
        player.setOp(true);
        try {
            this.setGuiValue("labels.main-homes", "&aMy Bases");
            this.setGuiValue("labels.category-economy", "&dCoins");
            this.menus.openMain(player);
            final MenuHolder main = this.holder(player);
            final int homes = main.getEntries().indexOf("homes");
            assertTrue(homes >= 0, "the main menu lists homes");
            assertEquals(this.colored("&aMy Bases"), this.name(main.getInventory().getItem(homes)),
                    "the main menu's homes row says what gui.yml says");
            this.menus.open(player, MenuHolder.Type.CATEGORIES, 0);
            final MenuHolder categories = this.holder(player);
            final int economy = categories.getEntries().indexOf(GuiCommandRegistry.ECONOMY);
            assertTrue(economy >= 0, "the category screen lists economy");
            assertEquals(this.colored("&dCoins"), this.name(categories.getInventory().getItem(economy)),
                    "a category row says what gui.yml says");
        } finally {
            this.ess.getGuiConfig().reloadConfig();
        }
    }

    @Test
    public void playerAndEconomyActionLabelsFollowGuiYml() {
        final PlayerMock viewer = this.player("Actionlabeler");
        viewer.setOp(true);
        final PlayerMock target = this.player("Actiontarget");
        try {
            this.setGuiValue("labels.action-whois", "&aAbout them");
            this.setGuiValue("labels.economy-give", "&bHand money");
            this.menus.openPlayerDetail(viewer, target.getName(), MenuHolder.Type.MAIN);
            final MenuHolder detail = this.holder(viewer);
            final int whois = detail.getEntries().indexOf("whois");
            assertTrue(whois >= 0, "the player page lists whois");
            assertEquals(this.colored("&aAbout them"), this.name(detail.getInventory().getItem(whois)),
                    "a player action label says what gui.yml says");
            this.menus.open(viewer, MenuHolder.Type.ECONOMY_PLAYER, 0, target.getName(), null,
                    MenuHolder.Type.PLAYERS);
            final MenuHolder economy = this.holder(viewer);
            final int give = economy.getEntries().indexOf("give");
            assertTrue(give >= 0, "the economy page lists give");
            assertEquals(this.colored("&bHand money"), this.name(economy.getInventory().getItem(give)),
                    "an economy action label says what gui.yml says");
        } finally {
            this.ess.getGuiConfig().reloadConfig();
        }
    }

    @Test
    public void navigationAndButtonLabelsFollowGuiYml() {
        final PlayerMock player = this.player("Buttonlabeller");
        player.setOp(true);
        player.addAttachment(this.ess, "essence.home", true);
        final User user = this.ess.getUser(player);
        for (int i = 0; i < 50; i++) {
            user.setHome(this.homeName(i), new Location(this.world, i, 64, i));
        }
        try {
            this.setGuiValue("labels.nav-next", "&aMore");
            this.setGuiValue("labels.nav-previous", "&bBack one");
            this.setGuiValue("labels.nav-back", "&cUp");
            this.setGuiValue("labels.nav-close", "&7Bye");
            this.setGuiValue("labels.button-search", "&bFind");
            this.setGuiValue("labels.button-search-again", "&bFind again");
            this.setGuiValue("labels.button-economy-commands", "&6All economy commands");
            this.menus.open(player, MenuHolder.Type.HOMES, 0);
            final MenuHolder first = this.holder(player);
            assertEquals(this.colored("&aMore"), this.name(first.getInventory().getItem(MenuHolder.SLOT_NEXT)),
                    "the Next button says what gui.yml says");
            this.menus.open(player, MenuHolder.Type.HOMES, 1);
            final MenuHolder second = this.holder(player);
            assertEquals(this.colored("&bBack one"),
                    this.name(second.getInventory().getItem(MenuHolder.SLOT_PREVIOUS)),
                    "the Previous button says what gui.yml says");
            this.menus.openMain(player);
            final MenuHolder main = this.holder(player);
            assertEquals(this.colored("&cUp"), this.name(main.getInventory().getItem(MenuHolder.SLOT_BACK)),
                    "the Back button says what gui.yml says");
            assertEquals(this.colored("&7Bye"), this.name(main.getInventory().getItem(MenuHolder.SLOT_CLOSE)),
                    "the Close button says what gui.yml says");
            this.menus.open(player, MenuHolder.Type.PLAYERS, 0);
            final MenuHolder players = this.holder(player);
            assertEquals(this.colored("&bFind"), this.name(players.getInventory().getItem(MenuHolder.SLOT_ACTION)),
                    "the player search button says what gui.yml says");
            this.menus.open(player, MenuHolder.Type.PLAYERS, 0, null, "economy", MenuHolder.Type.MAIN);
            final MenuHolder economy = this.holder(player);
            assertEquals(this.colored("&6All economy commands"),
                    this.name(economy.getInventory().getItem(MenuHolder.SLOT_ACTION)),
                    "the economy commands button says what gui.yml says");
            this.menus.open(player, MenuHolder.Type.SEARCH, 0, "steve", null, MenuHolder.Type.MAIN);
            final MenuHolder search = this.holder(player);
            assertEquals(this.colored("&bFind again"), this.name(search.getInventory().getItem(MenuHolder.SLOT_ACTION)),
                    "the search again button says what gui.yml says");
        } finally {
            this.ess.getGuiConfig().reloadConfig();
        }
    }

    private void setGuiValue(final String path, final String value) {
        this.ess.getGuiConfig().getConfig().setProperty(path, value);
    }

    private String name(final ItemStack stack) {
        assertNotNull(stack, "expected an item in that slot");
        assertNotNull(stack.getItemMeta(), "expected item meta in that slot");
        return stack.getItemMeta().getDisplayName();
    }

    private String colored(final String input) {
        return ChatColor.translateAlternateColorCodes('&', input);
    }

    private String homeName(final int index) {
        return index < 10 ? "h0" + index : "h" + index;
    }

    private PlayerMock player(final String name) {
        this.serial++;
        final PlayerMock player = this.server.addPlayer(name + this.serial);
        this.created.add(player);
        return player;
    }

    /**
     * A prompt owns the one temporary sign it opened. While a prompt was waiting, editing any other sign had
     * that edit cancelled and its text taken as the answer: the shop sign was never written, and a menu
     * command ran with its words.
     */
    @Test
    public void aPromptDoesNotTakeTheTextOfAnotherSign() {
        final PlayerMock player = this.player("Signer");
        player.addAttachment(this.ess, "essence.gui.use", true);
        player.addAttachment(this.ess, "essence.exp", true);
        player.addAttachment(this.ess, "essence.exp.give", true);
        this.menus.open(player, MenuHolder.Type.EXP, 0, player.getName(), null, MenuHolder.Type.MAIN);
        final MenuHolder exp = this.holder(player);
        assertTrue(exp.getEntries().contains("give"), "the screen offers the row that asks for an amount");
        this.menus.handleClick(player, exp, exp.getEntries().indexOf("give"), ClickType.LEFT);
        assertTrue(this.menus.hasPendingSignInput(player), "the row asks for the amount on the sign editor");

        final Block elsewhere = this.world.getBlockAt(100, 64, 100);
        final SignChangeEvent sign = new SignChangeEvent(elsewhere, player,
                new String[]{"my", "shop", "50", ""});
        this.server.getPluginManager().callEvent(sign);

        assertFalse(sign.isCancelled(), "a sign that is not the prompt's is written as usual");
        assertTrue(this.menus.hasPendingSignInput(player), "and the prompt is still waiting for its own answer");
    }

    private static String titleCase(final String value) {
        return value.isEmpty() ? value : value.substring(0, 1).toUpperCase(Locale.ROOT) + value.substring(1);
    }
}
