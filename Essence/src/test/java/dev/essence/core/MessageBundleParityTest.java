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
     * Bundles allowed to lag the base bundle. A bundle that is not listed here and does not mirror
     * the base fails {@link #testEveryBundleIsMirroredOrKnownToLag}, so a new locale file cannot
     * arrive without someone deciding whether it has to track the base.
     */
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
            final Map<String, String> mirrored = readBundle(bundle);
            final List<String> missing = new ArrayList<>();
            for (final String key : base.keySet()) {
                if (!mirrored.containsKey(key)) {
                    missing.add(key);
                }
            }
            assertTrue(missing.isEmpty(), bundle + " is missing " + missing.size()
                    + " key(s) that " + BASE_BUNDLE + " has, so an English user sees the base text instead of this file's"
                    + " (sync the bundle): " + missing);
        }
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

    private static Map<String, String> readBundle(final String bundle) throws IOException {
        final URL url = MessageBundleParityTest.class.getResource("/" + bundle);
        assertNotNull(url, "message bundle " + bundle + " is not on the test classpath");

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
