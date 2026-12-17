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
package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import org.bukkit.command.PluginCommand;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the numbered usage keys reach a player, not just the bundle.
 *
 * <p>{@link dev.essence.core.CommandUsageKeyChainTest} checks the catalogue's shape and the ledger of commands that
 * still carry only the unnumbered key. That is a claim about the bundle; this class is the other half: every
 * command the bundle gives a numbered chain to actually collects it through {@code EssenceCommand}'s constructor,
 * and the dispatcher's help block prints every line of the chain, for the shapes a single-line command cannot
 * show.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandUsageHelpBlockTest {

    /** The two commands here carry more than one shape, which is what the help block exists to list. */
    private static final List<String> MULTI_SHAPE = Arrays.asList("warn", "togglejail");

    private static final String BASE_BUNDLE = "messages.properties";

    private static final Pattern NUMBERED = Pattern.compile("(.+)CommandUsage(\\d+)");

    private ServerMock server;
    private Essence ess;
    private Properties bundle;

    @BeforeAll
    public void loadServerAndPlugin() throws IOException {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.bundle = readBaseBundle();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * The count is a floor rather than an equality on purpose: {@code I18n} resolves a key through the locale
     * bundle before the base, so a locale may carry a numbered line the base does not. {@code /essence} is that
     * case today - {@code messages_en.properties} still holds {@code essenceCommandUsage9}, one of the two stale
     * keys ESSE-73 left in place deliberately - and the reader collects nine lines where the base declares eight.
     * What must never happen is the reader collecting fewer than the base declares, which is the gap this class
     * exists for.
     */
    @Test
    public void everyDeclaredUsageChainIsReadByItsCommand() {
        int checked = 0;
        for (final String name : this.ess.getDescription().getCommands().keySet()) {
            final int declared = this.declaredChain(name);
            if (declared == 0) {
                continue;
            }
            checked++;
            final EssenceCommand command = this.command(name);
            final int collected = command.getUsageStrings().size();
            assertTrue(collected >= declared,
                    "/" + name + " declares " + declared + " numbered usage line(s) but EssenceCommand collected "
                            + collected + ", so the help block shows fewer shapes than the catalogue documents (or "
                            + "none at all)");
        }
        assertTrue(checked > 100, "only " + checked + " commands were held to their usage chain, so the bundle or "
                + "plugin.yml was read from somewhere unintended");
    }

    @Test
    public void theHelpBlockPrintsEveryShapeOfAMultiShapeCommand() throws Exception {
        for (final String name : MULTI_SHAPE) {
            final int declared = this.declaredChain(name);
            assertTrue(declared > 1, "/" + name + " no longer declares more than one shape, so this case proves "
                    + "nothing about a list of them");

            this.drainConsole();
            final PluginCommand command = this.server.getPluginCommand(name);
            assertNotNull(command, "plugin.yml no longer declares /" + name);
            this.ess.onCommand(this.server.getConsoleSender(), command, name, new String[0]);
            final String said = this.drainConsole();

            assertTrue(said.contains(this.rendered("commandHelpLine1", name)),
                    "/" + name + " with no arguments did not open the help block. It said: " + said);
            for (int index = 1; index <= declared; index++) {
                final String usage = this.rendered(name + "CommandUsage" + index).replace("<command>", name);
                assertTrue(said.contains(usage),
                        "/" + name + " printed " + said + " but not shape " + index + ", " + usage);
            }
        }
    }

    /** How many numbered usage lines the bundle gives a command, counted the way the reader counts them. */
    private int declaredChain(final String name) {
        final TreeSet<Integer> indices = new TreeSet<>();
        for (final String key : this.bundle.stringPropertyNames()) {
            final Matcher matcher = NUMBERED.matcher(key);
            if (matcher.matches() && matcher.group(1).equals(name)) {
                indices.add(Integer.valueOf(matcher.group(2)));
            }
        }
        if (indices.isEmpty()) {
            return 0;
        }
        assertTrue(indices.contains(Integer.valueOf(1)), "/" + name + " declares numbered usage keys " + indices
                + " but not CommandUsage1, so EssenceCommand collects none of them");
        for (int position = 0; position < indices.size(); position++) {
            assertTrue(indices.contains(Integer.valueOf(position + 1)), "/" + name + " declares numbered usage keys "
                    + indices + " with a gap, so the reader stops before " + (position + 1));
        }
        return indices.size();
    }

    /** A command instance wired to the loaded plugin, without going through the dispatcher. */
    private EssenceCommand command(final String name) {
        try {
            final Class<?> type = Class.forName(EssenceCommand.class.getPackage().getName() + ".Command" + name);
            final EssenceCommand command = (EssenceCommand) type.getDeclaredConstructor().newInstance();
            command.setEssence(this.ess);
            return command;
        } catch (final ReflectiveOperationException ex) {
            throw new IllegalStateException("no command class for /" + name, ex);
        }
    }

    /** The wording a sender reads for a translation key, as plain text. */
    private String rendered(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private String drainConsole() {
        final MessageTarget console = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder builder = new StringBuilder();
        String message = console.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = console.nextMessage();
        }
        return plain(builder.toString());
    }

    private static Properties readBaseBundle() throws IOException {
        final URL url = CommandUsageHelpBlockTest.class.getResource("/" + BASE_BUNDLE);
        assertNotNull(url, "message bundle " + BASE_BUNDLE + " is not on the test classpath");

        final Properties properties = new Properties();
        try (InputStream stream = url.openStream();
             Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }
}
