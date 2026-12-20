package dev.essence.core.gui;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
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
     * The detector behind the guard has to see the row that shifted a whole row's fields during this branch's
     * first attempt: {@code sell|<item|hand|all> [amount]} parses with {@code hand} as its command, which is how
     * a prompt holding the separator turns a working row into an undeclared one.
     */
    @Test
    public void theSeparatorDetectorFindsTheRowThatShiftedItsFields() {
        assertTrue(this.spansSeparator("sell|<item|hand|all> [amount]", '<', '>'),
                "a prompt group holding the field separator is exactly what the guard exists for");
        assertFalse(this.spansSeparator("sell|<item/hand/all> [amount]", '<', '>'),
                "spelled with / the row is the shape the guard allows");
    }

    /**
     * A row whose command the plugin does not declare cannot run at all: the click dispatches a
     * label no command map holds, so the row answers nothing. Addon rows are exempt because their
     * command is declared in the addon's own plugin.yml, which this test classpath does not carry,
     * and {@link GuiCommandRegistry#requiredPlugin} already gates them on the addon being enabled.
     */
    /**
     * Every row is offered only to a player holding its node, and a row that states none is gated on the node the
     * dispatcher checks for its command - {@code essence.<command>}, with {@code /r} reading {@code essence.msg}
     * ({@code User#getPermissionNode}). A node {@code plugin.yml} never declares is held by nobody, so the row is
     * offered to nobody: the moderation list's unmute row stated no node and was gated on {@code essence.unmute},
     * which is not a node, so a moderator holding {@code essence.mute} never saw the entry although {@code /unmute}
     * answers them. The row was stricter than the command, which hides a working command rather than opening one.
     */
    @Test
    public void everyRowIsGatedOnANodeThePluginDeclares() throws IOException {
        final Set<String> declared = pluginPermissionNodes();
        final List<String> unknown = new ArrayList<>();
        for (final GuiCommand row : GuiCommandRegistry.all()) {
            if (GuiCommandRegistry.requiredPlugin(row) != null) {
                continue;
            }
            final String node = row.getPermissionNode() != null ? row.getPermissionNode()
                    : "essence." + ("r".equals(commandWord(row)) ? "msg" : commandWord(row));
            if (!declaresNode(declared, node)) {
                unknown.add(row.getId() + " -> " + node);
            }
        }
        assertTrue(unknown.isEmpty(),
                "Rows gated on a node plugin.yml does not declare, so no permission can show them: " + unknown);
    }

    /** The Bukkit command a row runs, lower-cased, which is the name the dispatcher authorizes. */
    private static String commandWord(final GuiCommand row) {
        return row.getCommand().split(" ")[0].toLowerCase(Locale.ENGLISH);
    }

    /** Whether a declared node covers this one, treating {@code <...>} in either as any name. */
    private static boolean declaresNode(final Set<String> declared, final String node) {
        if (declared.contains(node)) {
            return true;
        }
        final String pattern = "^" + node.replace(".", "\\.").replace("<", "[^.]*").replace(">", "") + "$";
        for (final String candidate : declared) {
            final String candidatePattern = candidate.replace(".", "\\.").replace("<", "[^.]*").replace(">", "");
            if (node.matches(candidatePattern) || candidate.matches(pattern)) {
                return true;
            }
        }
        return false;
    }

    /** Every node {@code plugin.yml} declares, under {@code permissions:}. */
    private static Set<String> pluginPermissionNodes() throws IOException {
        final Set<String> nodes = new LinkedHashSet<>();
        final InputStream stream = GuiCommandRegistryTest.class.getClassLoader().getResourceAsStream("plugin.yml");
        assertNotNull(stream, "plugin.yml is not on the test classpath");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"))) {
            String line;
            boolean inPermissions = false;
            while ((line = reader.readLine()) != null) {
                if ("permissions:".equals(line)) {
                    inPermissions = true;
                } else if (inPermissions && line.matches("^  [^ ].*:$")) {
                    nodes.add(line.trim().substring(0, line.trim().length() - 1));
                }
            }
        }
        return nodes;
    }

    @Test
    public void everyRowCommandsSomethingThePluginDeclares() throws IOException {
        final Set<String> declared = pluginCommandLabels();
        final List<String> unknown = new ArrayList<>();
        for (final GuiCommand row : GuiCommandRegistry.all()) {
            if (GuiCommandRegistry.requiredPlugin(row) != null) {
                continue;
            }
            final String word = row.getCommand().split(" ")[0].toLowerCase(Locale.ENGLISH);
            if (!declared.contains(word)) {
                unknown.add(row.getId() + " -> /" + row.getCommand());
            }
        }
        assertTrue(unknown.isEmpty(), "Rows whose command the plugin does not declare: " + unknown);
    }

    /**
     * A {@code TABLE} row is split on {@code |}, so a prompt group that holds one ends the row's argument list
     * and shifts every later field: {@code sell|<item|hand|all> [amount]} left the row dispatching {@code /hand}
     * with the rest of the prompt as its material. The separator can never be part of a prompt.
     */
    @Test
    public void noPromptGroupInARowSpansItsFieldSeparator() {
        final List<String> shifted = new ArrayList<>();
        for (final String raw : GuiCommandRegistry.rawRows()) {
            if (this.spansSeparator(raw, '<', '>') || this.spansSeparator(raw, '[', ']')) {
                shifted.add(raw);
            }
        }
        assertTrue(shifted.isEmpty(), "Rows whose prompt group holds the | that splits the row: " + shifted);
    }

    private boolean spansSeparator(final String raw, final char open, final char close) {
        for (int start = raw.indexOf(open); start >= 0; start = raw.indexOf(open, start + 1)) {
            final int end = raw.indexOf(close, start);
            if (end < 0 || raw.substring(start, end).indexOf('|') >= 0) {
                return true;
            }
        }
        return false;
    }


    /**
     * {@code /editsign} reads set|clear|copy|paste first, and the sign it edits is the one in front of the
     * player: the row cannot be pinned by a click in a test, so its shape is pinned here.
     */
    @Test
    public void theEditsignRowNamesTheActionItTakes() {
        final GuiCommand editsign = GuiCommandRegistry.get("editsign");
        assertNotNull(editsign, "the items list offers /editsign");
        assertEquals(Arrays.asList("<action>", "[line]", "[text]"), editsign.getArguments(),
                "/editsign reads set|clear|copy|paste, so a bare row answered with its usage line");
    }

    /**
     * A prompt is only a label: the person reads it, so a row that names the wrong value is answered in
     * the wrong order even though every answer lands where the row puts it. These two rows cannot be
     * pinned by a click for that reason.
     */
    @Test
    public void theSetworthRowAsksForAnItemAndAPrice() {
        final GuiCommand setworth = GuiCommandRegistry.get("setworth");
        assertNotNull(setworth, "the economy list offers /setworth");
        assertEquals(Arrays.asList("<item>", "<price>"), setworth.getArguments(),
                "/setworth reads [item] <price>; asking for a player priced an item named after the player");
    }

    @Test
    public void theCreatekitRowAsksForTheDelayTheCommandRequires() {
        final GuiCommand createkit = GuiCommandRegistry.get("createkit");
        assertNotNull(createkit, "the items list offers /createkit");
        assertEquals(Arrays.asList("<name>", "<delay>"), createkit.getArguments(),
                "/createkit requires <kitname> <delay>; an optional delay lets a person send one the command refuses");
    }

    /**
     * {@code /burn} reads {@code <player> <seconds>} and refuses one argument with its usage line, so its
     * second prompt must be required: an optional one lets a person send the one-argument form.
     */
    @Test
    public void theBurnRowAsksForTheDurationTheCommandRequires() {
        final GuiCommand burn = GuiCommandRegistry.get("burn");
        assertNotNull(burn, "the utilities list offers /burn");
        assertEquals(Arrays.asList("<player>", "<duration>"), burn.getArguments(),
                "/burn requires <player> <seconds>; an optional duration lets a person send the form it refuses");
        assertFalse(GuiCommand.isOptional(burn.getArguments().get(1)),
                "the duration prompt is optional, so the click can send /burn <player> alone");
    }

    /**
     * {@code /thunder} refuses with its usage line when it is given no argument at all ({@code
     * Commandthunder.java:20-22}), so its only prompt cannot be optional: a person who leaves the field blank
     * clicks through to a command that reads out its usage and does nothing.
     */
    @Test
    public void theThunderRowAsksForTheValueTheCommandRequires() {
        final GuiCommand thunder = GuiCommandRegistry.get("thunder");
        assertNotNull(thunder, "the world list offers /thunder");
        assertEquals(Collections.singletonList("<true/false/duration>"), thunder.getArguments(),
                "/thunder reads true|false or a duration, and refuses an empty argument list");
        assertFalse(GuiCommand.isOptional(thunder.getArguments().get(0)),
                "an optional prompt lets the click send /thunder alone, which the command answers with its usage");
    }

    /**
     * A prompt names the value the person types. These five rows named the wrong value, so a person read
     * the label, answered in the shape it asked for, and the command read the answer as something else.
     * A click cannot pin them - the answer lands where the row puts it either way - so the rows themselves
     * are pinned.
     */
    @Test
    public void theEffectRowsAskForTheValueTheirCommandReads() {
        final GuiCommand speed = GuiCommandRegistry.get("speed");
        assertNotNull(speed, "the utilities list offers /speed");
        assertEquals(Arrays.asList("<speed>"), speed.getArguments(),
                "/speed reads a mode and a speed; its second argument is not a player");

        final GuiCommand ice = GuiCommandRegistry.get("ice");
        assertNotNull(ice, "the utilities list offers /ice");
        assertEquals(Arrays.asList("[player]"), ice.getArguments(),
                "/ice reads a player to freeze; a radius is not a player");

        final GuiCommand ext = GuiCommandRegistry.get("ext");
        assertNotNull(ext, "the utilities list offers /ext");
        assertEquals(Arrays.asList("[player]"), ext.getArguments(),
                "/ext reads a player to extinguish; a radius is not a player");

        final GuiCommand remove = GuiCommandRegistry.get("remove");
        assertNotNull(remove, "the utilities list offers /remove");
        assertEquals(Arrays.asList("<mob/all>", "[radius]"), remove.getArguments(),
                "/remove reads what to remove first; a radius alone removes nothing");

        final GuiCommand potion = GuiCommandRegistry.get("potion");
        assertNotNull(potion, "the items list offers /potion");
        assertEquals(Arrays.asList("effect:<effect>", "power:<power>", "duration:<duration>"),
                potion.getArguments(),
                "/potion reads effect:/power:/duration: tokens, so a bare potion name answers with the usage line");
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

    /** Every label the command map answers to: the declared commands and the aliases plugin.yml gives them. */
    private static Set<String> pluginCommandLabels() throws IOException {
        final Set<String> labels = new LinkedHashSet<>(pluginCommands());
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
                } else if (inCommands && line.matches("^    aliases: ?\\[.*\\]$")) {
                    final String aliases = line.substring(line.indexOf('[') + 1, line.lastIndexOf(']'));
                    for (final String alias : aliases.split(",")) {
                        if (!alias.trim().isEmpty()) {
                            labels.add(alias.trim().toLowerCase(Locale.ENGLISH));
                        }
                    }
                }
            }
        }
        return labels;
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
