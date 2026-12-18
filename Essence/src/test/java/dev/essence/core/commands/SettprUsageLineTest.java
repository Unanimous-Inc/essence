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

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A command's shipped usage line must name the arguments the command reads: `plugin.yml`'s line is what `/help`
 * renders verbatim, so a line that leaves an argument out teaches a command the parser will refuse.
 */
public class SettprUsageLineTest {

    /**
     * {@code /settpr} reads {@code args[0]} as the world and only then looks at {@code args[1]}
     * ({@code Commandsettpr.java:23-31}). A usage line that starts at {@code center} sends an operator to
     * {@code /settpr center 100}, which the command answers with {@code invalidWorld} for the world named "center".
     */
    @Test
    public void theSettprUsageLineNamesTheWorldBeforeTheParameter() throws IOException {
        final String usage = usageLine("settpr");
        assertNotNull(usage, "plugin.yml declares a usage line for settpr");
        assertTrue(usage.contains("<world>"),
                "/settpr reads the world first, so its usage line must name it: " + usage);
    }

    /** The {@code usage:} line of one command in {@code plugin.yml}, read from the test classpath. */
    private static String usageLine(final String command) throws IOException {
        final InputStream stream = SettprUsageLineTest.class.getClassLoader().getResourceAsStream("plugin.yml");
        assertNotNull(stream, "plugin.yml is not on the test classpath");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"))) {
            String line;
            boolean inCommand = false;
            while ((line = reader.readLine()) != null) {
                if (("  " + command + ":").equals(line)) {
                    inCommand = true;
                    continue;
                }
                if (!inCommand) {
                    continue;
                }
                if (line.startsWith("    usage: ")) {
                    return line.substring("    usage: ".length()).trim();
                }
                if (line.startsWith("  ") && !line.startsWith("    ")) {
                    return null;
                }
            }
        }
        return null;
    }
}
