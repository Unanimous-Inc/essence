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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds a translation to the arguments the base bundle passes to {@code MessageFormat}.
 *
 * <p>A key presence check cannot see the shape of drift this catches: a translation that drops
 * {@code {0}} renders without the player's name, and one that invents {@code {0}} where the base
 * has none renders the literal text <code>{0}</code> to every user, because {@code MessageFormat}
 * prints an argument it was not given rather than failing. Neither shows up in a bundle that is
 * otherwise complete.</p>
 *
 * <p>Twelve languages already diverge in this way - 57 keys across 20 bundles - and most of those
 * are a translation that restructured a sentence and no longer needs the argument, which is the
 * translator's call rather than a defect. They are listed below so the suite is honest about what
 * exists, and any <em>new</em> divergence fails: a translator who drops an argument from a key not
 * on this list has to either restore it or add the key here with the reason. A key that is fixed
 * later may stay listed; the list is a record, not a budget.</p>
 */
public class MessageArgumentParityTest {

    private static final String BASE_BUNDLE = "messages.properties";

    private static final String ENGLISH_BUNDLE = "messages_en.properties";

    private static final Pattern ARGUMENT = Pattern.compile("\\{(\\d+)");

    private static final Pattern BUNDLE_NAME = Pattern.compile("messages.*\\.properties");

    /**
     * The keys whose translation passes a different set of arguments than the base does, per bundle. Each one is a
     * sentence a translator restructured, or an argument the base stopped passing; none of them is new work for this
     * test, and a key absent from this map must pass exactly the base's arguments.
     */
    private static final Map<String, Set<String>> KNOWN_DIVERGENCES = divergences();

    @Test
    public void testNoTranslationPassesArgumentsTheBaseDoesNot() throws IOException {
        final Map<String, String> base = readBundle(BASE_BUNDLE);
        final List<String> unaccounted = new ArrayList<>();

        for (final Map.Entry<String, URL> entry : findBundles().entrySet()) {
            final String bundle = entry.getKey();
            if (BASE_BUNDLE.equals(bundle) || ENGLISH_BUNDLE.equals(bundle)) {
                continue;
            }
            final Map<String, String> translated = readBundle(bundle);
            final Set<String> known = KNOWN_DIVERGENCES.containsKey(bundle)
                    ? KNOWN_DIVERGENCES.get(bundle) : Collections.<String>emptySet();
            for (final Map.Entry<String, String> message : translated.entrySet()) {
                final String baseValue = base.get(message.getKey());
                if (baseValue == null || known.contains(message.getKey())) {
                    continue;
                }
                if (!argumentsOf(baseValue).equals(argumentsOf(message.getValue()))) {
                    unaccounted.add(bundle + ": " + message.getKey() + " passes " + argumentsOf(message.getValue())
                            + " where " + BASE_BUNDLE + " passes " + argumentsOf(baseValue));
                }
            }
        }

        assertTrue(unaccounted.isEmpty(), "these translations pass a different set of arguments than the base,"
                + " so MessageFormat renders a missing argument as literal text or drops a value the player needs;"
                + " restore the arguments or add the key to KNOWN_DIVERGENCES with the reason it differs: "
                + unaccounted);
    }

    @Test
    public void testTheKnownDivergencesStillExistInTheSameBundles() throws IOException {
        final Map<String, String> base = readBundle(BASE_BUNDLE);
        final List<String> gone = new ArrayList<>();

        for (final Map.Entry<String, Set<String>> entry : KNOWN_DIVERGENCES.entrySet()) {
            for (final String key : entry.getValue()) {
                final Map<String, String> translated = readBundle(entry.getKey());
                if (!translated.containsKey(key)) {
                    continue;
                }
                if (argumentsOf(base.get(key)).equals(argumentsOf(translated.get(key)))) {
                    gone.add(entry.getKey() + ": " + key);
                }
            }
        }

        assertTrue(gone.isEmpty(), "these keys no longer diverge, so their entry in KNOWN_DIVERGENCES can go: " + gone);
    }

    /**
     * The argument indices a message passes, with a doubled quote collapsed first because
     * {@code MessageFormat} reads {@code ''} as a literal quote rather than as the start of a quoted run.
     *
     * @param message the message text as the bundle holds it
     * @return the indices it passes, in order, without duplicates
     */
    private static Set<String> argumentsOf(final String message) {
        final Set<String> arguments = new LinkedHashSet<>();
        if (message == null) {
            return arguments;
        }
        final Matcher matcher = ARGUMENT.matcher(message.replace("''", "'"));
        while (matcher.find()) {
            arguments.add(matcher.group(1));
        }
        return arguments;
    }

    private static Map<String, Set<String>> divergences() {
        final Map<String, Set<String>> divergences = new LinkedHashMap<>();
        add(divergences, "messages_bg.properties", "versionMismatchAll", "whoisSpeed");
        add(divergences, "messages_da.properties", "mutedUserSpeaks", "sudoExempt");
        add(divergences, "messages_de.properties", "mutedUserSpeaks", "sudoExempt");
        add(divergences, "messages_es.properties", "muteNotifyFor", "mutedUserSpeaks", "sudoExempt", "weatherStorm", "weatherSun");
        add(divergences, "messages_et.properties", "antiBuildBreak");
        add(divergences, "messages_fr.properties", "mailFormat", "pTimeSetFixed");
        add(divergences, "messages_ga_IE.properties", "addedToOthersAccount");
        add(divergences, "messages_he.properties", "failedToCloseConfig", "failedToWriteConfig", "gameMode", "helpPlugin",
                "jailReleased", "kill", "killExempt", "kitGiveTo");
        add(divergences, "messages_it.properties", "mutedUserSpeaks", "sudoExempt");
        add(divergences, "messages_ja.properties", "itemId", "teleportRequestAllCancelled");
        add(divergences, "messages_ko.properties", "mutedUserSpeaks");
        add(divergences, "messages_lt.properties", "jailNotifyJailed", "jailNotifySentenceExtended", "mutedUserSpeaks", "sudoExempt");
        add(divergences, "messages_nl.properties", "mutedUserSpeaks", "playerBanned", "sudoExempt");
        add(divergences, "messages_pl.properties", "mutedUserSpeaks", "sudoExempt", "tempbanIpJoin");
        add(divergences, "messages_pt_BR.properties", "itemType", "mutedUserSpeaks", "sudoExempt");
        add(divergences, "messages_ro.properties", "action", "addedToOthersAccount", "itemsCsvNotLoaded", "mutedUserSpeaks", "sudoExempt");
        add(divergences, "messages_sv.properties", "action", "addedToOthersAccount", "enableUnlimited", "mutedUserSpeaks", "sudoExempt");
        add(divergences, "messages_tr.properties", "action");
        add(divergences, "messages_vi.properties", "discordErrorInvalidPerms", "mutedUserSpeaks");
        add(divergences, "messages_zh_HK.properties", "infoPages", "mutedUserSpeaks", "sudoExempt");
        return Collections.unmodifiableMap(divergences);
    }

    private static void add(final Map<String, Set<String>> divergences, final String bundle, final String... keys) {
        divergences.put(bundle, Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(keys))));
    }

    private static Map<String, String> readBundle(final String bundle) throws IOException {
        final URL url = MessageArgumentParityTest.class.getResource("/" + bundle);
        assertNotNull(url, "message bundle " + bundle + " is not on the test classpath");
        return MessageBundleFixtures.read(url);
    }

    private static Map<String, URL> findBundles() throws IOException {
        return MessageBundleFixtures.findBundles();
    }
}
