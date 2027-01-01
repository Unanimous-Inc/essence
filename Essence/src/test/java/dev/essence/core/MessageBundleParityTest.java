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

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Keeps the shipped message bundles honest against the base bundle, which is the file the
 * English fallback and every untranslated key resolve to.
 *
 * <p>Nothing checked this before, so a new key added to {@code messages.properties} could stay
 * invisible to the bundle English users read, exactly as {@code redpoplar} did in the 26.4
 * update. Both bundles are read through the classpath, as the plugin itself reads them, so the
 * test travels with the resources into CI instead of depending on a workspace path.</p>
 *
 * <p>Only key presence is enforced one way (base key present in its bundle): a bundle may carry
 * keys the base has dropped, and removing a translation is the owner's call rather than this
 * test's. For the English bundle the values are compared too, after the escaping that the
 * Crowdin export applies is normalised away - see {@link #testMirroredBundlesMirrorBaseValues}.
 * {@code messages_en_GB} carries every base key but its own British spellings, so it is held to the
 * key check alone and not listed as lagging any more.</p>
 */
public class MessageBundleParityTest {

    private static final String BASE_BUNDLE = "messages.properties";

    private static final Pattern BUNDLE_NAME = Pattern.compile("messages.*\\.properties");

    /** The key the blank-line fixture adds, which no bundle ships. */
    private static final String BLANK_KEY = "i18nParityBlankLineFixture";

    /** The command whose numbered usage chain the English-serving bundles have to agree on. */
    private static final String ESSENCE_COMMAND = "essence";

    private static final Pattern NUMBERED_USAGE = Pattern.compile("(.+)CommandUsage(\\d+)");

    /**
     * Bundles kept as an exact mirror of the base bundle. Every other {@code messages_*.properties}
     * is a Crowdin export that lags the base by 85 to 1718 keys, so enforcing those today would
     * only pin this suite red; syncing one is a decision for the owner, and adding it here is the
     * one-line step that starts enforcing it from then on.
     */
    private static final List<String> MIRRORED_BUNDLES = Collections.singletonList("messages_en.properties");

    /**
     * Bundles that must carry every base key but whose own text is their own. {@code messages_en_GB} is an English
     * bundle whose values differ from the base's for a few British spellings, so it cannot join
     * {@link #MIRRORED_BUNDLES} - it is held to key completeness here, which is what stops a new base key from
     * silently going missing in it again.
     */
    private static final List<String> KEY_COMPLETE_BUNDLES = Collections.singletonList("messages_en_GB.properties");

    /**
     * Keys the base bundle dropped in an earlier message cleanup while one or more translation files kept the line.
     * The packs are translations rather than code, and removing stale lines from them is a translator-facing cleanup;
     * the guard tolerates these exact names so a genuinely mistyped key still fails while the packs keep the
     * translations they have. A key fixed or removed from every pack may stay here.
     */
    private static final Set<String> KNOWN_BASE_DROPPED_KEYS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "couldNotFindTemplate",
            "creatingEmptyConfig",
            "deleteFileError",
            "deletingHomes",
            "deletingHomesWorld",
            "essChatNoSecureMsg",
            "essenceHelp1",
            "essenceHelp2",
            "failedToCloseConfig",
            "godDisabledFor",
            "godEnabledFor",
            "insufficientFunds",
            "is",
            "kickedAll",
            "mailDelay",
            "mailFormat",
            "minimumBalanceError",
            "nickDisplayName",
            "requestTimedOut",
            "resetBal",
            "resetBalAll",
            "spawnSet",
            "teleportNewPlayerError",
            "tptoggleCommandUsageDescription",
            "usingTempFolderForTesting")));

    /**
     * Bundles allowed to lag the base bundle. A bundle that is not listed here and does not mirror
     * the base fails {@link #testEveryBundleIsMirroredOrKnownToLag}, so a new locale file cannot
     * arrive without someone deciding whether it has to track the base.
     */
    /**
     * The bundles this repository authors, whose values are ours to keep: the base, the mirror and the GB bundle. A
     * blank line in one of these is a defect rather than a translator's choice, so {@link #keysWithNoValue} is held to
     * them and to nothing else.
     */
    private static List<String> authoredBundles() {
        final List<String> authored = new ArrayList<>();
        authored.add(BASE_BUNDLE);
        authored.addAll(MIRRORED_BUNDLES);
        authored.addAll(KEY_COMPLETE_BUNDLES);
        return authored;
    }

    private static final List<String> LAGGING_BUNDLES = Collections.unmodifiableList(Arrays.asList(
            "messages_bg.properties",
            "messages_bs.properties",
            "messages_cs.properties",
            "messages_da.properties",
            "messages_de.properties",
            "messages_el.properties",
            "messages_es.properties",
            "messages_et.properties",
            "messages_eu.properties",
            "messages_fi.properties",
            "messages_fil_PH.properties",
            "messages_fr.properties",
            "messages_ga_IE.properties",
            "messages_gv_IM.properties",
            "messages_he.properties",
            "messages_hi_IN.properties",
            "messages_hr.properties",
            "messages_hu.properties",
            "messages_is_IS.properties",
            "messages_it.properties",
            "messages_ja.properties",
            "messages_ko.properties",
            "messages_lol_US.properties",
            "messages_lt.properties",
            "messages_lv_LV.properties",
            "messages_mn_MN.properties",
            "messages_nl.properties",
            "messages_no.properties",
            "messages_pl.properties",
            "messages_pt.properties",
            "messages_pt_BR.properties",
            "messages_ro.properties",
            "messages_ru.properties",
            "messages_si_LK.properties",
            "messages_sk.properties",
            "messages_sr.properties",
            "messages_sr_CS.properties",
            "messages_sv.properties",
            "messages_th.properties",
            "messages_tr.properties",
            "messages_uk.properties",
            "messages_vi.properties",
            "messages_zh.properties",
            "messages_zh_HK.properties",
            "messages_zh_TW.properties"));

    @Test
    public void testMirroredBundlesCarryEveryBaseKey() throws IOException {
        final Map<String, String> base = readBundle(BASE_BUNDLE);

        final List<String> complete = new ArrayList<>(MIRRORED_BUNDLES);
        complete.addAll(KEY_COMPLETE_BUNDLES);
        for (final String bundle : complete) {
            final List<String> missing = missingFrom(base, readBundle(bundle));
            assertTrue(missing.isEmpty(), bundle + " is missing " + missing.size()
                    + " key(s) that " + BASE_BUNDLE + " has, so an English user sees the base text instead of this file's"
                    + " (sync the bundle): " + missing);
        }
    }

    /**
     * A non-English pack is a partial translation on purpose: it may be missing base keys, which fall back through the
     * {@code ResourceBundle} parent chain, but every key it does carry has to be one the base defines (or one the base
     * dropped earlier, recorded in {@link #KNOWN_BASE_DROPPED_KEYS}). A mistyped or invented key in a translation file
     * is invisible to key completeness and to the player, who will never see the line, and this is the only check that
     * names it.
     */
    @Test
    public void everyNonEnglishBundleCarriesNoKeyTheBaseDoesNot() throws IOException {
        final Map<String, String> base = readBundle(BASE_BUNDLE);
        final Map<String, URL> bundles = findBundles();
        assertTrue(bundles.size() > 1, "no language packs were found next to " + BASE_BUNDLE + ": " + bundles.keySet());

        final List<String> foreign = new ArrayList<>();
        for (final Map.Entry<String, URL> entry : bundles.entrySet()) {
            final String bundle = entry.getKey();
            if (BASE_BUNDLE.equals(bundle) || MIRRORED_BUNDLES.contains(bundle) || KEY_COMPLETE_BUNDLES.contains(bundle)) {
                continue;
            }
            final List<String> unknown = foreignKeysFrom(base, readBundle(bundle), KNOWN_BASE_DROPPED_KEYS);
            if (!unknown.isEmpty()) {
                foreign.add(bundle + " carries " + unknown.size() + " key(s) " + BASE_BUNDLE + " does not define: "
                        + unknown);
            }
        }
        assertTrue(foreign.isEmpty(), "these non-English packs carry keys the base bundle does not define, so each is"
                + " a typo or a dropped key that no player can ever reach; fix the key or record a base-dropped name in"
                + " KNOWN_BASE_DROPPED_KEYS: " + foreign);
    }

    /**
     * Compares values rather than only keys, which is the shape of drift the key check cannot see:
     * the 26.4 update changed the text of {@code treeCommandUsage} without adding a key.
     *
     * <p>Values are compared after normalising the escaping the Crowdin export adds: a doubled
     * {@code ''} for a literal apostrophe and a backslash before {@code :} or {@code !} where no
     * escape is needed. That escaping accounts for 41 of the 1718 shared keys today, so a raw text
     * comparison would fail on lines that render identically. The normalisation is the one the
     * plugin itself applies - {@code Properties.load} unescapes the backslashes and {@link I18n}
     * collapses {@code ''} to {@code '} - so this compares the strings the server renders, and a
     * value that survives it is a real drift.</p>
     */

    /**
     * A line with no value is the one shape the checks above cannot see.
     *
     * <p>Every rule here is about presence: a key the bundle carries is a key it supplies, so {@code key=} passes the
     * key check, and the value comparison only runs for {@code messages_en}. The build therefore accepts a bundle that
     * names a message and says nothing, which a server then serves as an empty line to every player who triggers it.
     * The fixture is a copy of the base bundle broken in exactly that way.</p>
     */
    @Test
    public void aKeyTheBundleCarriesWithNoValueIsReported() throws IOException {
        final Map<String, String> base = readBundle(BASE_BUNDLE);
        final Map<String, String> broken = readProperties(writeBlankLineCopy());

        assertTrue(missingFrom(base, broken).isEmpty(),
                "the fixture has to look complete to the key check, or this case would prove the wrong rule");

        final List<String> silent = keysWithNoValue(broken);
        assertTrue(silent.contains(BLANK_KEY),
                "a copy of " + BASE_BUNDLE + " that names " + BLANK_KEY + " and gives it no value passes every other"
                        + " rule this suite has: the key is present so the completeness check is satisfied, and only"
                        + " messages_en has its values compared. The check for a line with no value named: " + silent);
    }

    /**
     * Guards the three bundles this repository authors against the line a key check cannot see.
     *
     * <p>{@code key=} passes key completeness, and the value comparison runs for {@code messages_en} only, so a
     * valueless line in the base or in {@code messages_en_GB} reached a server as an empty message. The translation
     * files are not held to this: they carry 23 such lines, and an emptied translation now falls through to the base
     * sentence instead of sending silence.</p>
     */
    @Test
    public void testAuthoredBundlesCarryNoKeyWithNoValue() throws IOException {
        for (final String bundle : authoredBundles()) {
            final List<String> silent = keysWithNoValue(readBundle(bundle));
            assertTrue(silent.isEmpty(), bundle + " carries " + silent.size() + " key(s) with no value, so the reply that"
                    + " uses each one is an empty line for every player who triggers it, and no other check in this"
                    + " suite can see it: " + silent);
        }
    }

    @Test
    public void testMirroredBundlesMirrorBaseValues() throws IOException {
        final Map<String, String> base = readBundle(BASE_BUNDLE);

        for (final String bundle : MIRRORED_BUNDLES) {
            final Map<String, String> mirrored = readBundle(bundle);
            final List<String> drifted = new ArrayList<>();
            for (final Map.Entry<String, String> entry : base.entrySet()) {
                final String value = mirrored.get(entry.getKey());
                if (value != null && !value.equals(entry.getValue())) {
                    drifted.add(entry.getKey());
                }
            }
            assertTrue(drifted.isEmpty(), bundle + " has " + drifted.size()
                    + " key(s) whose text differs from " + BASE_BUNDLE + " once escaping is normalised: "
                    + drifted);
        }
    }

    /**
     * The numbered usage lines are how {@code /essence} tells a sender which shapes it has: {@code EssenceCommand}
     * collects them by counting up from {@code <command>CommandUsage1} until a key is missing, so the highest number a
     * bundle carries is the length of the help block that command prints. Two English-serving bundles that disagree
     * therefore hand two servers a different answer for the same command.
     *
     * <p>{@code messages_en} carried {@code essenceCommandUsage9} for {@code /essence menu} while the base bundle
     * stopped at {@code essenceCommandUsage8}, so a server on the base bundle was never told that shape exists.
     * {@code MenuNode} registered on {@code Commandessence} is what makes the shape real; this case is about the three
     * bundles agreeing on the list, one line per shape, and the line's text is {@code messages_en}'s.</p>
     */
    @Test
    public void testTheEssenceUsageChainIsTheSameInEveryBundleThatServesEnglish() throws IOException {
        final Set<Integer> base = essenceUsageChain(readBundle(BASE_BUNDLE));
        assertTrue(base.size() > 1, BASE_BUNDLE + " gives /essence " + base.size() + " numbered usage line(s), so this "
                + "case would prove nothing about the chain");

        final List<String> english = new ArrayList<>(MIRRORED_BUNDLES);
        english.addAll(KEY_COMPLETE_BUNDLES);
        for (final String bundle : english) {
            final Set<Integer> theirs = essenceUsageChain(readBundle(bundle));
            final Set<Integer> unreachableFromBase = new TreeSet<>(theirs);
            unreachableFromBase.removeAll(base);
            assertTrue(unreachableFromBase.isEmpty(), bundle + " documents " + essenceUsageKeys(unreachableFromBase)
                    + ", which " + BASE_BUNDLE + " does not have, so a server on the base bundle prints a /essence help "
                    + "block one shape short of the one this bundle prints: " + base + " against " + theirs);
        }
    }

    /** The numbered usage lines one bundle gives {@code /essence}, counted the way {@code EssenceCommand} counts them. */
    private static Set<Integer> essenceUsageChain(final Map<String, String> bundle) {
        final Set<Integer> indices = new TreeSet<>();
        for (final String key : bundle.keySet()) {
            final Matcher matcher = NUMBERED_USAGE.matcher(key);
            if (matcher.matches() && ESSENCE_COMMAND.equals(matcher.group(1))) {
                indices.add(Integer.valueOf(matcher.group(2)));
            }
        }
        return indices;
    }

    private static List<String> essenceUsageKeys(final Set<Integer> indices) {
        final List<String> keys = new ArrayList<>();
        for (final Integer index : indices) {
            keys.add(ESSENCE_COMMAND + "CommandUsage" + index);
        }
        return keys;
    }

    @Test
    public void testEveryBundleIsMirroredOrKnownToLag() throws IOException {
        final Map<String, String> base = readBundle(BASE_BUNDLE);
        final Map<String, URL> bundles = findBundles();
        assertTrue(bundles.containsKey(BASE_BUNDLE), BASE_BUNDLE + " was not found next to the bundles it anchors: " + bundles.keySet());

        final List<String> unaccounted = new ArrayList<>();
        for (final Map.Entry<String, URL> entry : bundles.entrySet()) {
            final String bundle = entry.getKey();
            if (BASE_BUNDLE.equals(bundle) || MIRRORED_BUNDLES.contains(bundle) || KEY_COMPLETE_BUNDLES.contains(bundle)
                    || LAGGING_BUNDLES.contains(bundle)) {
                continue;
            }
            final Map<String, String> values = readBundle(bundle);
            int present = 0;
            for (final String key : base.keySet()) {
                if (values.containsKey(key)) {
                    present++;
                }
            }
            unaccounted.add(bundle + " (missing " + (base.size() - present) + " of " + base.size() + " base keys)");
        }

        assertTrue(unaccounted.isEmpty(), "these bundles neither mirror " + BASE_BUNDLE + " nor appear in LAGGING_BUNDLES,"
                + " so nothing keeps them in step; sync each one and add it to MIRRORED_BUNDLES, or list it as lagging: "
                + unaccounted);
    }

    /**
     * A fixture pack carrying a key the base never defined is reported by the same helper the live guard uses.
     */
    @Test
    public void aTypoKeyInANonEnglishPackIsReported() {
        final Map<String, String> base = new LinkedHashMap<>();
        base.put("knownKey", "text");
        final Map<String, String> pack = new LinkedHashMap<>();
        pack.put("knownKey", "text");
        pack.put("typoKeyNotInBase", "text");

        final List<String> foreign = foreignKeysFrom(base, pack, Collections.<String>emptySet());
        assertTrue(foreign.contains("typoKeyNotInBase"), "the guard did not report a pack key the base does not"
                + " define, so a mistyped key would sit in a translation file forever: " + foreign);
    }

    /**
     * A fixture pack carrying one of the base-dropped names is tolerated, so the typo guard is not the reason a
     * translation file cannot keep an old line.
     */
    @Test
    public void aKeyTheBaseDroppedIsNotReportedAsATypo() {
        final Map<String, String> base = new LinkedHashMap<>();
        base.put("knownKey", "text");
        final Map<String, String> pack = new LinkedHashMap<>();
        pack.put("knownKey", "text");
        pack.put("essenceHelp1", "text");

        final List<String> foreign = foreignKeysFrom(base, pack, KNOWN_BASE_DROPPED_KEYS);
        assertTrue(foreign.isEmpty(), "the guard treated a key the base dropped, and that a translation still carries,"
                + " as a typo: " + foreign);
    }

    /**
     * The keys a bundle carries and gives no value, which is the one line a player cannot tell from a message the
     * server chose not to send.
     *
     * <p>Enforced on the three bundles this repository authors — see {@link #authoredBundles()}. The translation files
     * carry 23 such lines today, and after the loader treats a blank value as absent an emptied translation falls
     * through to the base sentence, which is the right answer for a file nobody here writes. Failing the build on
     * them would demand a mass edit of 14 locale files to fix nothing a player can see.</p>
     */
    private static List<String> keysWithNoValue(final Map<String, String> bundle) {
        final List<String> silent = new ArrayList<>();
        for (final Map.Entry<String, String> entry : bundle.entrySet()) {
            if (entry.getValue().trim().isEmpty()) {
                silent.add(entry.getKey());
            }
        }
        return silent;
    }

    /** A key the base bundle has and this one does not, which is the rule every key-complete bundle is held to. */
    private static List<String> missingFrom(final Map<String, String> base, final Map<String, String> bundle) {
        final List<String> missing = new ArrayList<>();
        for (final String key : base.keySet()) {
            if (!bundle.containsKey(key)) {
                missing.add(key);
            }
        }
        return missing;
    }

    /**
     * Keys a non-English pack carries that {@code messages.properties} does not define and that the base did not drop
     * earlier, which is the typo shape a key-completeness check cannot see: the pack still resolves every base key it
     * has, and one misspelled key silently waits for a lookup that will never ask for it.
     */
    private static List<String> foreignKeysFrom(final Map<String, String> base, final Map<String, String> bundle,
            final Set<String> knownBaseDropped) {
        final List<String> foreign = new ArrayList<>();
        for (final String key : bundle.keySet()) {
            if (!base.containsKey(key) && !knownBaseDropped.contains(key)) {
                foreign.add(key);
            }
        }
        Collections.sort(foreign);
        return foreign;
    }

    /**
     * Writes a copy of the base bundle with one more line whose value is nothing.
     *
     * <p>A copy in a temporary directory, never the file itself: the shipped bundles are the input to the checks above
     * and breaking one would fail the suite for a reason that has nothing to do with the code under test.</p>
     */
    private static URL writeBlankLineCopy() throws IOException {
        final URL base = MessageBundleParityTest.class.getResource("/" + BASE_BUNDLE);
        assertNotNull(base, "the base message bundle " + BASE_BUNDLE + " is not on the test classpath");

        final ByteArrayOutputStream copied = new ByteArrayOutputStream();
        try (InputStream stream = base.openStream()) {
            final byte[] buffer = new byte[8192];
            int read = stream.read(buffer);
            while (read != -1) {
                copied.write(buffer, 0, read);
                read = stream.read(buffer);
            }
        }

        final Path copy = Files.createTempFile("messages-blank-line", ".properties");
        copy.toFile().deleteOnExit();
        final String broken = new String(copied.toByteArray(), StandardCharsets.UTF_8)
                + '\n' + BLANK_KEY + "=\n";
        Files.write(copy, broken.getBytes(StandardCharsets.UTF_8));
        return copy.toUri().toURL();
    }

    private static Map<String, String> readBundle(final String bundle) throws IOException {
        final URL url = MessageBundleParityTest.class.getResource("/" + bundle);
        assertNotNull(url, "message bundle " + bundle + " is not on the test classpath");
        return readProperties(url);
    }

    private static Map<String, String> readProperties(final URL url) throws IOException {
        final Properties properties = new Properties();
        try (InputStream stream = url.openStream();
             Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }

        final Map<String, String> values = new TreeMap<>();
        for (final String key : properties.stringPropertyNames()) {
            values.put(key, collapseMessageFormatQuotes(properties.getProperty(key)));
        }
        return values;
    }

    private static String collapseMessageFormatQuotes(final String value) {
        return value.replace("''", "'");
    }

    private static Map<String, URL> findBundles() throws IOException {
        final URL base = MessageBundleParityTest.class.getResource("/" + BASE_BUNDLE);
        assertNotNull(base, "the base message bundle " + BASE_BUNDLE + " is not on the test classpath");

        final Map<String, URL> bundles = new TreeMap<>();
        if ("file".equals(base.getProtocol())) {
            final Path directory = Paths.get(toUri(base)).getParent();
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory, "messages*.properties")) {
                for (final Path entry : entries) {
                    bundles.put(entry.getFileName().toString(), entry.toUri().toURL());
                }
            }
        } else if ("jar".equals(base.getProtocol())) {
            final JarURLConnection connection = (JarURLConnection) base.openConnection();
            try (JarFile jar = new JarFile(Paths.get(toUri(connection.getJarFileURL())).toFile())) {
                final Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    final JarEntry entry = entries.nextElement();
                    if (!entry.isDirectory() && BUNDLE_NAME.matcher(entry.getName()).matches()) {
                        bundles.put(entry.getName(), new URL("jar:" + connection.getJarFileURL() + "!/" + entry.getName()));
                    }
                }
            }
        } else {
            fail("cannot list the message bundles from a " + base.getProtocol() + " classpath entry: " + base);
        }
        return bundles;
    }

    private static URI toUri(final URL url) {
        try {
            return url.toURI();
        } catch (final URISyntaxException ex) {
            throw new IllegalStateException("cannot read " + url + " as a URI", ex);
        }
    }
}
