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

import dev.essence.core.commands.Commandafk;
import dev.essence.legacy.api.IEssence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class I18nFallbackTest {

    private static final String MISSING_KEY = "i18nFallbackTestMissingKey";
    private static final String OTHER_MISSING_KEY = "i18nFallbackTestOtherMissingKey";

    private I18n i18n;
    private Logger logger;
    private Handler countingHandler;
    private int missingKeyWarnings;

    @BeforeEach
    public void setUp() {
        final ISettings settings = mock(ISettings.class);
        when(settings.isDebug()).thenReturn(false);

        this.missingKeyWarnings = 0;
        this.countingHandler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                final String message = record.getMessage();
                if (record.getLevel() == Level.WARNING && message != null && message.contains("Missing translation key") && message.contains("using")) {
                    I18nFallbackTest.this.missingKeyWarnings++;
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        this.logger = Logger.getAnonymousLogger();
        this.logger.setUseParentHandlers(false);
        this.logger.addHandler(this.countingHandler);

        final IEssence ess = mock(IEssence.class);
        when(ess.getSettings()).thenReturn(settings);
        when(ess.getLogger()).thenReturn(this.logger);

        this.i18n = new I18n(ess);
        this.i18n.onEnable();
        this.i18n.updateLocale(Locale.ENGLISH.toLanguageTag());
    }

    @AfterEach
    public void tearDown() {
        this.i18n.onDisable();
        this.logger.removeHandler(this.countingHandler);
    }

    @Test
    public void testExistingKeyReturnsValue() {
        assertEquals("<dark_red>You don't have permission to speak in local chat.", I18n.tlLiteral("notAllowedToLocal"));
        assertEquals("<dark_red>You don't have permission to speak in the spy channel.", I18n.tlLiteral("notAllowedToSpy"));
    }

    @Test
    public void testMissingKeyReturnsPlaceholderInsteadOfThrowing() {
        assertEquals("[" + MISSING_KEY + "]", I18n.tlLiteral(MISSING_KEY));
    }

    @Test
    public void testHasKeyReflectsBundleContents() {
        assertTrue(I18n.hasKey("notAllowedToLocal"));
        assertTrue(I18n.hasKey("notAllowedToSpy"));
        assertFalse(I18n.hasKey(MISSING_KEY));
    }

    @Test
    public void testCommandUsageLoopStopsAtMissingKey() throws Exception {
        final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "command-usage-loop");
            thread.setDaemon(true);
            return thread;
        });
        try {
            final Future<Integer> future = executor.submit(() -> new Commandafk().getUsageStrings().size());
            assertTrue(future.get(10, TimeUnit.SECONDS) > 0);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void testMissingKeyWarningIsEmittedOncePerKey() {
        assertEquals("[" + MISSING_KEY + "]", I18n.tlLiteral(MISSING_KEY));
        assertEquals("[" + MISSING_KEY + "]", I18n.tlLiteral(MISSING_KEY));
        assertEquals(1, this.missingKeyWarnings);

        assertEquals("[" + OTHER_MISSING_KEY + "]", I18n.tlLiteral(OTHER_MISSING_KEY));
        assertEquals(2, this.missingKeyWarnings);
    }
}
