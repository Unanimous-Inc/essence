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
import java.util.Enumeration;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/**
 * Finds and reads the shipped message bundles through the classpath, the way the plugin reads them.
 *
 * <p>The test classpath is a directory in a plain build and the shadow jar in the packaged one, so a listing that
 * assumed a directory fails there and a listing that assumed a jar fails here. Both shapes are handled, which is why
 * this lives in one place instead of being re-derived per test - the derivation is the part that breaks.</p>
 */
public final class MessageBundleFixtures {

    private static final String BASE_BUNDLE = "messages.properties";

    private static final Pattern BUNDLE_NAME = Pattern.compile("messages.*\\.properties");

    private MessageBundleFixtures() {
    }

    /**
     * Every bundle next to the base bundle, by file name.
     *
     * @return the bundles and the URL to read each from
     * @throws IOException when the bundles cannot be listed
     */
    public static Map<String, URL> findBundles() throws IOException {
        final URL base = MessageBundleFixtures.class.getResource("/" + BASE_BUNDLE);
        if (base == null) {
            throw new IOException("the base message bundle " + BASE_BUNDLE + " is not on the test classpath");
        }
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
            throw new IOException("cannot list the message bundles from a " + base.getProtocol() + " classpath entry: " + base);
        }
        return bundles;
    }

    /**
     * One bundle's key-to-text pairs, read through {@code Properties.load} as the plugin reads them.
     *
     * @param bundle the URL of the bundle
     * @return the bundle's values, in key order
     * @throws IOException when the bundle cannot be read
     */
    public static Map<String, String> read(final URL bundle) throws IOException {
        final Properties properties = new Properties();
        try (InputStream stream = bundle.openStream();
             Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        final Map<String, String> values = new TreeMap<>();
        for (final String key : properties.stringPropertyNames()) {
            values.put(key, properties.getProperty(key));
        }
        return values;
    }

    private static URI toUri(final URL url) {
        try {
            return url.toURI();
        } catch (final URISyntaxException ex) {
            throw new IllegalStateException("cannot read " + url + " as a URI", ex);
        }
    }
}
