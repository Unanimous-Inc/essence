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
package dev.essence.core;

import dev.essence.legacy.api.IEssence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what a translation key resolves to when the locale's file defines it with no value.
 *
 * <p>{@code I18n#resolve:204-221} falls back only on {@code MissingResourceException}, so a key that is
 * <em>present but empty</em> in the locale's file resolves to the empty string and never reaches the base
 * bundle. Every other consumer of the bundle — a command reply, a mail notice, a protect refusal — then sends
 * nothing at all, and the operator sees a message that silently vanished instead of the English line the
 * bundle already carries. The blank line is the one shape a translation file cannot express on purpose:
 * {@code MessageBundleParityTest} only checks that the keys exist, so a key with no value ships.
 */
public class I18nBlankValueFallbackTest {

    private static final String KEY_WITH_BASE_VALUE = "notAllowedToLocal";
    private static final String KEY_ONLY_IN_THE_BLANK_FILE = "i18nBlankValueTestOnlyBlank";

    @TempDir
    File dataFolder;

    private I18n i18n;

    @BeforeEach
    public void writeBlankLocaleAndStart() throws IOException {
        final File messagesFolder = new File(this.dataFolder, "messages");
        if (!messagesFolder.mkdirs() && !messagesFolder.isDirectory()) {
            throw new IOException("could not create " + messagesFolder);
        }
        try (Writer writer = Files.newBufferedWriter(new File(messagesFolder, "messages_zz.properties").toPath(),
                StandardCharsets.UTF_8)) {
            writer.write(KEY_WITH_BASE_VALUE + "=\n");
            writer.write(KEY_ONLY_IN_THE_BLANK_FILE + "=\n");
        }

        final ISettings settings = mock(ISettings.class);
        when(settings.isDebug()).thenReturn(false);
        final IEssence ess = mock(IEssence.class);
        when(ess.getSettings()).thenReturn(settings);
        when(ess.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(ess.getDataFolder()).thenReturn(this.dataFolder);

        this.i18n = new I18n(ess);
        this.i18n.onEnable();
        this.i18n.updateLocale("zz");
        this.i18n.blockingLoadBundle(new Locale("zz"));
    }

    @AfterEach
    public void tearDown() {
        this.i18n.onDisable();
    }

    @Test
    public void aKeyTheLocaleLeftBlankResolvesToTheBaseValue() {
        final String base = I18n.tlLocale(Locale.ENGLISH, KEY_WITH_BASE_VALUE);
        assertEquals(base, I18n.tlLiteral(KEY_WITH_BASE_VALUE),
                "the locale file defines " + KEY_WITH_BASE_VALUE + " with no value and the player is told nothing"
                        + " at all: the base bundle carries the sentence, and a blank line in one translation file"
                        + " silently deleted the message from every reply that uses this key");
    }

    @Test
    public void aKeyBlankEverywhereStaysAVisiblePlaceholder() {
        assertEquals("[" + KEY_ONLY_IN_THE_BLANK_FILE + "]", I18n.tlLiteral(KEY_ONLY_IN_THE_BLANK_FILE),
                "a key that resolves to an empty string reads as a message the player simply did not receive;"
                        + " a key with no value anywhere has to degrade to the bracketed placeholder the missing-key"
                        + " path already prints");
    }
}
