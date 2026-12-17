package dev.essence.core.gui;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        final GuiCommand nyan = GuiCommandRegistry.get("nyan");
        assertNotNull(nyan, "the fun category lists nyan");
        assertEquals("essence", nyan.getCommand(), "nyan is an /essence tree node, not a Bukkit command");
        assertEquals(Collections.singletonList("nyan"), nyan.getArguments());

        final GuiCommand moo = GuiCommandRegistry.get("moo");
        assertNotNull(moo, "the fun category lists moo");
        assertEquals("essence", moo.getCommand(), "moo is an /essence tree node, not a Bukkit command");
        assertEquals(Collections.singletonList("moo"), moo.getArguments());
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
