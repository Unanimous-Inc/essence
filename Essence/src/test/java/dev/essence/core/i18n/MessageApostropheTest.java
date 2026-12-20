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
package dev.essence.core.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.text.MessageFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds a message that carries arguments to the parser that renders it, when its text has an apostrophe in it.
 *
 * <p>{@code MessageFormat} reads a single {@code '} as the start of a quoted run, so everything after it up to the
 * next quote is literal text: an argument inside that run is printed as {@code {1}} instead of the value, and the
 * apostrophe itself disappears. Every bundle escapes a literal apostrophe as {@code ''} for exactly this reason, and a
 * value that misses one loses whatever follows it — the player reads a sentence with a brace in it and the value they
 * were owed is gone.</p>
 *
 * <p>The values are read from the shipped bundles through {@link MessageBundleFixtures}, so this is the text a server
 * actually serves, parsed by the class that actually parses it.</p>
 */
public class MessageApostropheTest {

    private static final String BASE_BUNDLE = "messages.properties";

    private static final String ENGLISH_BUNDLE = "messages_en.properties";

    private static final String BRITISH_BUNDLE = "messages_en_GB.properties";

    @Test
    public void anApostropheDoesNotEatTheSecondArgument() throws IOException {
        final String rendered = render(BASE_BUNDLE, "discordCommandAccountResponseLinkedOther",
                "Steve", "Steve#1234");

        assertTrue(rendered.contains("Steve#1234"),
                "the linked Discord account is printed as literal text: " + rendered + " - the apostrophe in "
                        + "{0}'s opens a quoted run that swallows {1}, so the player is told their account is linked"
                        + " without being told which one");
        assertTrue(rendered.contains("Steve's account"),
                "the possessive lost its apostrophe: " + rendered + " - the value needs '' rather than ' so the"
                        + " parser reads a literal quote instead of starting a quoted run");
    }

    @Test
    public void anApostropheDoesNotEatTheDurationAndTheJailer() throws IOException {
        final String rendered = render(BASE_BUNDLE, "jailNotifySentenceExtended", "Alex", "10 minutes", "Sam");

        assertTrue(rendered.contains("10 minutes") && rendered.contains("Sam"),
                "the sentence that tells a jailed player who extended the sentence and by how much prints their names"
                        + " as literal braces: " + rendered);
        assertTrue(rendered.contains("jail's time"),
                "the possessive lost its apostrophe: " + rendered);
    }

    @Test
    public void everyEnglishBundleKeepsTheApostropheWhenTheMessageCarriesAnArgument() throws IOException {
        for (final String bundle : new String[] {ENGLISH_BUNDLE, BRITISH_BUNDLE}) {
            final String rendered = render(bundle, "worldGamemodeOff", "world_nether");
            assertTrue(rendered.contains("anyone's gamemode"),
                    bundle + " renders " + rendered + " - the apostrophe is gone, and a value that starts a quoted run"
                            + " here would eat any argument the sentence gained later");
        }
    }

    private static String render(final String bundle, final String key, final Object... arguments) throws IOException {
        final URL url = MessageApostropheTest.class.getResource("/" + bundle);
        final Map<String, String> values = MessageBundleFixtures.read(url);
        final String text = values.get(key);
        assertNotNull(text, key + " is not in " + bundle);
        return new MessageFormat(text).format(arguments);
    }
}
