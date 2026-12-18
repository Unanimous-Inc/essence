package dev.essence.core.gui;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guarantees that every command declared by the plugin is reachable from a menu. */
public class GuiCommandRegistryTest {

    @Test
    public void everyPluginCommandIsInTheGui() throws IOException {
        final Set<String> commands = GuiCommandRegistry.commands();
        final List<String> missing = new ArrayList<>();
        for (final String name : pluginCommands()) {
            if (!commands.contains(name.toLowerCase(Locale.ENGLISH))) {
                missing.add(name);
            }
        }
        assertTrue(missing.isEmpty(), "Commands missing from the GUI registry: " + missing);
    }

    /**
     * A row that deletes or punishes must ask for its second click. The flag lives in the fifth field; the
     * rows below carry their {@code true} in the fourth, so the confirmation they were written with is off
     * and one mis-click bans, kicks or deletes.
     */
    @Test
    public void everyRowThatDeletesOrPunishesAsksForItsConfirmation() {
        final List<String> destructive = Arrays.asList("ban", "banip", "tempban", "tempbanip", "kick", "kickall",
                "clearinventory", "delkit", "kitreset", "kill", "nuke", "suicide");
        final List<String> unconfirmed = new ArrayList<>();
        for (final String id : destructive) {
            final GuiCommand row = GuiCommandRegistry.get(id);
            assertNotNull(row, "the menu offers /" + id);
            if (!row.isConfirm()) {
                unconfirmed.add(id);
            }
        }
        assertTrue(unconfirmed.isEmpty(),
                "these rows run from one click because their \"true\" sits in the material field, not the confirm"
                        + " field: " + unconfirmed);
    }

    /**
     * {@code /nick} reads {@code [player] <nickname>}, so the row must ask for the player first: with
     * the nickname first, a person fills the fields in the order the row names them and the click
     * renames whichever player is called that nickname.
     *
     * <p>The chat category's row is the only nick row the menu has; the player page carries none, so
     * the red run's {@code player:nick} case is replaced here by the pin on the row that does exist.</p>
     */
    @Test
    public void theNickRowNamesThePlayerBeforeTheNickname() {
        final GuiCommand nick = GuiCommandRegistry.get("nick");
        assertNotNull(nick, "the chat list offers a nick row");
        assertEquals(Arrays.asList("[player]", "<nickname>"), nick.getArguments(),
                "/nick reads [player] <nickname>, so the target comes before the nickname");
    }

    /**
     * Rows whose label named a value the command does not read. Each one is pinned as the row it must be:
     * {@code /discordbroadcast} needs its channel, {@code /break} takes no radius, {@code /customtext}'s
     * second value is a page, {@code /powertool}'s argument is the command to bind and {@code /ping} echoes
     * whatever it is given.
     */
    @Test
    public void theRowsThatNamedTheWrongValueNameTheRightOne() {
        final GuiCommand discordbroadcast = GuiCommandRegistry.get("discordbroadcast");
        assertNotNull(discordbroadcast, "the admin list offers /discordbroadcast");
        assertEquals(Arrays.asList("<channel>", "<text>"), discordbroadcast.getArguments(),
                "/discordbroadcast reads <channel> <msg>, so a bare text answered with the usage line");

        final GuiCommand breakBlock = GuiCommandRegistry.get("break");
        assertNotNull(breakBlock, "the utilities list offers /break");
        assertEquals(Collections.<String>emptyList(), breakBlock.getArguments(),
                "/break breaks the block in front of the player; it reads no radius");

        final GuiCommand customtext = GuiCommandRegistry.get("customtext");
        assertNotNull(customtext, "the moderation list offers /customtext");
        assertEquals(Arrays.asList("<chapter>", "[page]"), customtext.getArguments(),
                "/customtext reads <chapter> [page]; its second value is a page, not text");

        final GuiCommand powertool = GuiCommandRegistry.get("powertool");
        assertNotNull(powertool, "the items list offers /powertool");
        assertEquals(Arrays.asList("[command]"), powertool.getArguments(),
                "/powertool binds the command typed, not an item: the item is the one in hand");

        final GuiCommand ping = GuiCommandRegistry.get("ping");
        assertNotNull(ping, "the chat list offers /ping");
        assertEquals(Arrays.asList("[text]"), ping.getArguments(),
                "/ping echoes what it is given; it does not read a player");
    }

    @Test
    public void aScreenActionWithTheWrongFieldCountIsRefused() {
        final IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> GuiCommandRegistry.screenAction("settings",
                        "paytoggle||paytoggle|GOLD_INGOT||false||essence.paytoggle"));

        assertTrue(thrown.getMessage().contains("8 fields"), thrown.getMessage());
        assertTrue(thrown.getMessage().contains("settings"), "the message names the table: " + thrown.getMessage());
    }

    @Test
    public void aScreenActionThatNamesNoPermissionIsRefused() {
        final IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> GuiCommandRegistry.screenAction("settings", "paytoggle||paytoggle|GOLD_INGOT|false||"));

        assertTrue(thrown.getMessage().contains("names no permission node"), thrown.getMessage());
    }

    @Test
    public void everyScreenActionNamesItsPermission() {
        for (final GuiCommand action : GuiCommandRegistry.forScreen("settings")) {
            assertNotNull(action.getPermissionNode(), action.getId() + " names a node");
            assertFalse(action.getPermissionNode().isEmpty(), action.getId() + " names a node");
        }
    }

    @Test
    public void everyCategoryHasCommands() {
        for (final String category : GuiCommandRegistry.CATEGORIES) {
            assertFalse(GuiCommandRegistry.forCategory(category).isEmpty(),
                    "Category has no commands: " + category);
        }
    }

    @Test
    public void playerActionsResolve() {
        final String[] actions = {"whois", "ban", "warn", "eco give", "mail send"};
        for (final String action : actions) {
            assertNotNull(GuiCommandRegistry.get("player:" + action), "Missing player action: " + action);
        }
    }

    @Test
    public void argumentDefinitionsAreParsed() {
        final GuiCommand pay = GuiCommandRegistry.get("pay");
        assertNotNull(pay);
        assertTrue(pay.needsInput());
        assertTrue(pay.getArguments().contains("<amount>"));
        assertTrue(pay.getArguments().contains("<player>"));

        final GuiCommand balance = GuiCommandRegistry.get("balance");
        assertNotNull(balance);
        assertFalse(balance.needsInput());

        final GuiCommand warn = GuiCommandRegistry.get("warn");
        assertNotNull(warn);
        assertTrue(GuiCommand.isOptional("[reason]"));
        assertFalse(GuiCommand.isOptional("[reason"));
    }

    @Test
    public void subcommandIdsResolveToTheirBaseCommand() {
        final GuiCommand reset = GuiCommandRegistry.get("eco reset");
        assertNotNull(reset);
        assertEquals("eco", reset.getCommand());
        assertTrue(reset.getArguments().contains("reset"));
        assertTrue(reset.isConfirm());
    }

    @Test
    public void prefixedPromptsAreParsed() {
        final String token = "c:<text>";
        assertTrue(GuiCommand.isPrompt(token));
        assertEquals("c:", GuiCommand.promptPrefix(token));
        assertEquals("text", GuiCommand.promptName(token));
        assertFalse(GuiCommand.isOptional(token));

        final GuiCommand sudoChat = GuiCommandRegistry.get("player:sudo chat");
        assertNotNull(sudoChat);
        assertTrue(sudoChat.getArguments().contains("c:<text>"));
        assertTrue(GuiCommandRegistry.get("player:sudo silent").getArguments().contains("-s"));
    }

    @Test
    public void funEntriesRunTheirEssenceTreeNodes() {
        assertTreeEntry("nyan");
        assertTreeEntry("moo");
    }

    /** The entry dispatches {@code /essence <node>}: the node is part of the command, not an argument. */
    private static void assertTreeEntry(final String node) {
        final GuiCommand entry = GuiCommandRegistry.get(node);
        assertNotNull(entry, "the fun category lists " + node);
        assertEquals("essence " + node, entry.getCommand(),
                "/" + node + " is an /essence tree node, not a Bukkit command");
        assertTrue(entry.getArguments().isEmpty(), "the node travels in the command field, not as an argument");
    }

    private static List<String> pluginCommands() throws IOException {
        final List<String> names = new ArrayList<>();
        final InputStream stream = GuiCommandRegistryTest.class.getClassLoader().getResourceAsStream("plugin.yml");
        assertNotNull(stream, "plugin.yml is not on the test classpath");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"))) {
            String line;
            boolean inCommands = false;
            while ((line = reader.readLine()) != null) {
                if ("commands:".equals(line)) {
                    inCommands = true;
                } else if ("permissions:".equals(line)) {
                    inCommands = false;
                } else if (inCommands && line.matches("^  [a-z0-9_-]+:")) {
                    names.add(line.substring(2, line.indexOf(':')));
                }
            }
        }
        return names;
    }
}
