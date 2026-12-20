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
package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.adventure.ComponentHolder;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.updatecheck.UpdateChecker;
import dev.essence.core.utils.VersionUtil;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins that a player on an unsupported server is told which class put them there.
 *
 * <p>{@code serverUnsupportedClass} needs an argument - {@code Status determining class: {0}} - and the command passed
 * none, so the line an operator reads names the placeholder instead of the class. {@code MessageFormat} prints an
 * argument it was not given rather than failing, so nothing in the suite could see it: the bundles agree with each other
 * and only the call site was short.</p>
 *
 * <p>The branch is reachable only while {@code VersionUtil.supportStatusClass} is set, which production does by walking
 * {@code unsupportedServerClasses} against {@code Bukkit.getName()} or probing known-bad marker classes - neither of
 * which a test JVM can be. The case seeds that field with the value the scan would have written and drives the real
 * branch, the same way the paid-kit case seeds the command-cost map the mock leaves null.</p>
 */
public class VersionUnsupportedClassMessageTest {

    private static final String STATUS_CLASS = "dev.example.LegacyEssentialsClass";

    private ServerMock server;
    private Essence ess;
    private Field statusClassField;
    private String previousStatusClass;

    @BeforeEach
    public void setUp() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        // The command's last step fetches version information from GitHub. Under TESTING the plugin builds no update
        // checker at all, so the fetch task would throw on a null checker and MockBukkit would blame this case for it.
        final UpdateChecker checker = mock(UpdateChecker.class);
        when(checker.getVersionMessages(anyBoolean(), anyBoolean(), any(CommandSource.class))).thenReturn(new ComponentHolder[0]);
        final Field checkerField = Essence.class.getDeclaredField("updateChecker");
        checkerField.setAccessible(true);
        checkerField.set(this.ess, checker);

        this.statusClassField = VersionUtil.class.getDeclaredField("supportStatusClass");
        this.statusClassField.setAccessible(true);
        this.previousStatusClass = (String) this.statusClassField.get(null);
        this.statusClassField.set(null, STATUS_CLASS);
    }

    @AfterEach
    public void tearDown() throws Exception {
        this.statusClassField.set(null, this.previousStatusClass);
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @Test
    public void theUnsupportedServerClassIsNamedRatherThanLeftAsAPlaceholder() throws Exception {
        final CommandSender captured = mock(CommandSender.class);
        final VersionCommand command = new VersionCommand();
        final Field essenceField = EssenceTreeNode.class.getDeclaredField("ess");
        essenceField.setAccessible(true);
        essenceField.set(command, this.ess);

        command.run(new CommandSource(this.ess, captured), "version", new String[0]);

        final ArgumentCaptor<String> said = ArgumentCaptor.forClass(String.class);
        verify(captured, atLeastOnce()).sendMessage(said.capture());

        final StringBuilder lines = new StringBuilder();
        for (final String line : said.getAllValues()) {
            lines.append(line).append('\n');
        }
        assertTrue(lines.toString().contains(STATUS_CLASS),
                "the operator was not told which class made their server unsupported; they were told: " + lines);
        assertFalse(lines.toString().contains("{0}"),
                "a message reached the operator with an unfilled placeholder in it: " + lines);
    }
}
