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

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.punishments.PunishmentMenu;
import dev.essence.core.punishments.PunishmentStatus;
import dev.essence.core.punishments.PunishmentVisibility;
import org.bukkit.World;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionDefault;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits every row a command menu draws against the live plugin: a row the screen offers a viewer who holds its
 * node has to run. The row's click builds a command line and dispatches it as the viewer, so a row whose command
 * the plugin has not registered, whose module is switched off, or whose command asks for a node nobody told the
 * viewer about answers with a refusal the menu never hinted at.
 *
 * <p>Each row gets a fresh player who holds nothing but the row's own node - every {@code default: true} node is
 * denied first, so a node a player is handed for free cannot make a broken row look green. The row is run through
 * the same call the click makes, with the viewer's own name for every prompt, and the reply is read for the three
 * sentences a row that cannot work answers with: the permission refusal, the access refusal and the disabled
 * command line.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class GuiRowClickAuditTest {

    /** The permission refusal, which names the node {@code User#isAuthorized} was asked for. */
    private static final String REFUSED = "You do not have the";
    /** What a command answers under a sub-command node narrower than the row's own. */
    private static final String NO_ACCESS = "You do not have access to";
    /** What the dispatcher answers for a command whose module is switched off. */
    private static final String DISABLED = "is disabled.";

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("rowworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = false;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.closeInventory();
            player.disconnect();
        }
    }

    /**
     * Every row the command menus offer a holder of the row's own node must run for that viewer.
     */
    @Test
    public void everyCommandRowTheMenuOffersARowHolderRuns() {
        final List<String> broken = new ArrayList<>();
        for (final String category : GuiCommandRegistry.CATEGORIES) {
            for (final GuiCommand row : GuiCommandRegistry.forCategory(category)) {
                if (GuiCommandRegistry.requiredPlugin(row) != null) {
                    continue;
                }
                final PlayerMock viewer = this.rowHolder(row);
                this.menus.open(viewer, MenuHolder.Type.COMMANDS, 0, null, category, MenuHolder.Type.CATEGORIES);
                final MenuHolder holder = this.holder(viewer);
                if (holder == null || !holder.getEntries().contains(row.getId())) {
                    continue;
                }
                final String word = row.getCommand().split(" ")[0].toLowerCase(Locale.ENGLISH);
                assertNotNull(this.server.getPluginCommand(word),
                        "the menu offered row '" + row.getId() + "' for a command the server has not registered: /"
                                + word);
                final String said = this.click(viewer, row);
                final String offence = refusal(said);
                if (offence != null) {
                    broken.add(row.getId() + " (/" + row.getCommand() + ", shown for "
                            + visibilityNode(row) + "): " + offence);
                }
                viewer.disconnect();
            }
        }
        assertTrue(broken.isEmpty(), "Rows the menu offered a holder of the row's own node, then refused: " + broken);
    }

    /**
     * A row that opens a screen is offered on the same rule: the screen has to open for the viewer the row was
     * shown to.
     */
    @Test
    public void everyScreenRowTheScreenOffersItsHolderOpens() {
        final List<String> broken = new ArrayList<>();
        for (final GuiCommand row : GuiCommandRegistry.forScreen("settings")) {
            final PlayerMock viewer = this.rowHolder(row);
            this.menus.open(viewer, MenuHolder.Type.SETTINGS, 0, viewer.getName(), null, MenuHolder.Type.MAIN);
            final MenuHolder holder = this.holder(viewer);
            assertNotNull(holder, "the settings screen did not open for a holder of " + visibilityNode(row));
            if (!holder.getEntries().contains(row.getId())) {
                viewer.disconnect();
                continue;
            }
            final String said = this.click(viewer, row);
            final String offence = refusal(said);
            if (offence != null) {
                broken.add("settings:" + row.getId() + " (/" + row.getCommand() + "): " + offence);
            }
            viewer.disconnect();
        }
        assertTrue(broken.isEmpty(), "Settings rows offered to a holder of the row's node, then refused: " + broken);
    }

    /**
     * The experience screen's own rows follow the same rule: each row it offers a holder of the row's node has to
     * run. The screen is opened for the viewer, the way the main menu's exp entry opens it.
     */
    @Test
    public void everyExpScreenRowTheScreenOffersItsHolderRuns() {
        final List<String> broken = new ArrayList<>();
        for (final GuiCommand row : GuiCommandRegistry.forScreen("exp")) {
            final PlayerMock viewer = this.rowHolder(row);
            this.menus.open(viewer, MenuHolder.Type.EXP, 0, viewer.getName(), null, MenuHolder.Type.MAIN);
            final MenuHolder holder = this.holder(viewer);
            assertNotNull(holder, "the experience screen did not open for a holder of " + visibilityNode(row));
            if (holder.getEntries().contains(row.getId())) {
                final String offence = refusal(this.click(viewer, row));
                if (offence != null) {
                    broken.add("exp:" + row.getId() + " (/" + row.getCommand() + "): " + offence);
                }
            }
            viewer.disconnect();
        }
        assertTrue(broken.isEmpty(), "Experience rows offered to a holder of the row's node, then refused: " + broken);
    }

    /**
     * The other side of the gate: a row that states the node its command reads is still offered to a holder of that
     * node, so the narrowed gate hides the row from the viewers the command refuses and nobody else.
     */
    @Test
    public void aRowGatedOnTheNodeItsCommandReadsIsStillOfferedToAHolderOfIt() {
        final List<String> narrowed = Arrays.asList("punishments menu", "reports", "ticket", "blocklog lookup",
                "blocklog rollback", "customenchants", "enderchest", "tpo", "fireball");
        for (final String id : narrowed) {
            final GuiCommand row = GuiCommandRegistry.get(id);
            assertNotNull(row, "the catalogue keeps the row " + id);
            assertNotNull(row.getPermissionNode(), "the row " + id + " states the node its command reads");
            final PlayerMock viewer = this.rowHolder(row);
            this.menus.open(viewer, MenuHolder.Type.COMMANDS, 0, null, row.getCategory(),
                    MenuHolder.Type.CATEGORIES);
            final MenuHolder holder = this.holder(viewer);
            assertNotNull(holder, "the " + row.getCategory() + " category did not open for a holder of "
                    + visibilityNode(row));
            assertTrue(holder.getEntries().contains(id),
                    "a holder of " + visibilityNode(row) + " was not offered the row " + id);
            viewer.disconnect();
        }
    }

    /**
     * The voting module ships switched off, so the two rows that run /vote cannot work: the chat category must not
     * offer them while the module is off. The catalogue keeps them for a server that turns voting on.
     */
    @Test
    public void aRowWhoseModuleIsOffIsNotOffered() {
        final GuiCommand vote = GuiCommandRegistry.get("vote");
        assertNotNull(vote, "the catalogue keeps the vote row for a server that turns the module on");
        assertFalse(this.ess.getModules().isCommandEnabled("vote"),
                "the fixture expects the shipped voting module to be switched off");
        final PlayerMock viewer = this.rowHolder(vote);
        this.menus.open(viewer, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.CHAT,
                MenuHolder.Type.CATEGORIES);
        final MenuHolder holder = this.holder(viewer);
        assertNotNull(holder, "the chat category did not open for a holder of essence.vote");
        assertFalse(holder.getEntries().contains("vote"),
                "the chat category offered the vote row while the voting module is switched off");
    }

    /**
     * The punishments row gates on the history family, not only its base node: /punishments answers a viewer
     * holding any per-status view node, so the economy category must offer the row to the same viewer.
     */
    @Test
    public void thePunishmentsMenuRowIsOfferedToAHolderOfAnyPerStatusViewNode() {
        for (final PunishmentStatus status : PunishmentStatus.values()) {
            final String statusNode = PunishmentVisibility.STATUS_PREFIX + status.id();
            final PlayerMock viewer = this.viewerWith("essence.punishments", statusNode);
            this.menus.open(viewer, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.ECONOMY,
                    MenuHolder.Type.CATEGORIES);
            final MenuHolder holder = this.holder(viewer);
            assertNotNull(holder, "the economy category did not open for a holder of " + statusNode);
            assertTrue(holder.getEntries().contains("punishments menu"),
                    "a holder of " + statusNode + " alone was not offered the punishments menu row");
            viewer.disconnect();
        }
    }

    /**
     * The punishments row a per-status holder is shown is the one /punishments answers: running it opens the
     * history screen instead of a refusal.
     */
    @Test
    public void thePunishmentsMenuRowOfferedToAPerStatusHolderRuns() {
        final GuiCommand row = GuiCommandRegistry.get("punishments menu");
        assertNotNull(row, "the catalogue keeps the punishments menu row");
        final PlayerMock viewer = this.viewerWith("essence.punishments", "essence.punishments.view.expired");
        this.menus.open(viewer, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.ECONOMY,
                MenuHolder.Type.CATEGORIES);
        final MenuHolder holder = this.holder(viewer);
        assertNotNull(holder, "the economy category did not open for a holder of essence.punishments.view.expired");
        assertTrue(holder.getEntries().contains(row.getId()),
                "a holder of essence.punishments.view.expired was not offered the punishments menu row");
        final String said = this.click(viewer, row);
        assertFalse(said.contains(REFUSED) || said.contains(NO_ACCESS),
                "the punishments row offered to a per-status holder was refused: " + said);
        assertTrue(viewer.getOpenInventory() != null
                        && viewer.getOpenInventory().getTopInventory().getHolder() instanceof PunishmentMenu,
                "clicking the punishments row did not open the history screen: " + said);
    }

    /**
     * The other side of the family gate: a viewer who holds the dispatch node but no view node opens no
     * punishment history, so the economy category must not offer the row.
     */
    @Test
    public void thePunishmentsMenuRowIsNotOfferedWithoutAViewNode() {
        final PlayerMock viewer = this.viewerWith("essence.punishments");
        this.menus.open(viewer, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.ECONOMY,
                MenuHolder.Type.CATEGORIES);
        final MenuHolder holder = this.holder(viewer);
        assertNotNull(holder, "the economy category did not open for a holder of essence.punishments");
        assertFalse(holder.getEntries().contains("punishments menu"),
                "the punishments menu row was offered to a viewer who holds no punishment view node");
        viewer.disconnect();
    }

    /** The sentence a refusal is, or null when the reply carries none. */
    private static String refusal(final String said) {
        if (said.contains(REFUSED) || said.contains(NO_ACCESS) || said.contains(DISABLED)) {
            return said.trim();
        }
        return null;
    }

    /** The node the row is offered on: the one it states, else the one the dispatcher checks for its command. */
    private static String visibilityNode(final GuiCommand row) {
        if (row.getPermissionNode() != null) {
            return row.getPermissionNode();
        }
        return "essence." + dispatchWord(row);
    }

    /** The node the dispatcher checks for the row's command, lower-cased as the dispatcher reads it. */
    private static String dispatchWord(final GuiCommand row) {
        final String word = row.getCommand().split(" ")[0].toLowerCase(Locale.ENGLISH);
        return "r".equals(word) ? "msg" : word;
    }

    /** A fresh viewer holding the row's node and nothing else; every free node is denied first. */
    private PlayerMock rowHolder(final GuiCommand row) {
        final String dispatch = "essence." + dispatchWord(row);
        return dispatch.equals(visibilityNode(row))
                ? this.viewerWith(visibilityNode(row))
                : this.viewerWith(visibilityNode(row), dispatch);
    }

    /** A fresh viewer holding only the named nodes; every free node is denied first. */
    private PlayerMock viewerWith(final String... nodes) {
        final PlayerMock viewer = this.server.addPlayer("Rowaudit" + (++this.serial));
        this.ess.getUser(viewer);
        for (final Permission permission : this.ess.getDescription().getPermissions()) {
            final PermissionDefault value = permission.getDefault();
            if (PermissionDefault.TRUE.equals(value) || PermissionDefault.NOT_OP.equals(value)) {
                this.attach(viewer, permission.getName(), false);
            }
        }
        for (final String node : nodes) {
            this.attach(viewer, node, true);
        }
        return viewer;
    }

    private void attach(final PlayerMock player, final String node, final boolean value) {
        this.attachments.add(player.addAttachment(this.ess, node, value));
    }

    /** Runs the row the way the click does - the same call {@link MenuManager} makes after its prompts. */
    private String click(final PlayerMock viewer, final GuiCommand row) {
        this.drain(viewer);
        final List<String> answers = new ArrayList<>();
        for (final String token : row.getArguments()) {
            if (GuiCommand.isPrompt(token)) {
                answers.add(GuiCommand.isOptional(token) ? "" : viewer.getName());
            }
        }
        this.menus.runCommand(viewer, row, null, answers.isEmpty() ? Collections.<String>emptyList() : answers);
        return this.drain(viewer);
    }

    private MenuHolder holder(final PlayerMock player) {
        if (player.getOpenInventory() == null || player.getOpenInventory().getTopInventory() == null) {
            return null;
        }
        final Object holder = player.getOpenInventory().getTopInventory().getHolder();
        return holder instanceof MenuHolder ? (MenuHolder) holder : null;
    }

    private String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }
}
