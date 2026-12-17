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
package dev.essence.core.config.edit;

import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.legacy.api.IEssence;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The message bundle of one locale held as a draft of keys and values.
 *
 * <p>The file the menus edit is the plugin's own override, {@code messages/messages_<locale>.properties}: the bundled
 * bundles live in the jar and cannot be written. Opening the document creates that override from the bundled bundle of
 * the same locale when it is not there yet, so an admin starts from the real text rather than from one blank key.</p>
 *
 * <p>Comments and key order are kept: the document rewrites the lines that changed and appends keys it added, which
 * keeps a hand-arranged bundle readable in a diff.</p>
 */
public final class PropertiesDocument extends ConfigDocument {
    private final List<String> lines;
    private final Map<String, String> values;

    private PropertiesDocument(final String id, final String targetId, final File file, final byte[] original,
                               final List<String> lines, final Map<String, String> values) {
        super(id, targetId, file, original);
        this.lines = lines;
        this.values = values;
    }

    /**
     * Opens the override file for the plugin's current locale, creating it from the jar's bundle when it is missing.
     *
     * @param ess the plugin, for its data folder and current locale
     * @param id the name the menu shows
     * @param targetId the reload target that validates and reloads the bundles
     * @return the draft
     * @throws ConfigCandidateException when the override exists but cannot be read
     */
    public static PropertiesDocument read(final IEssence ess, final String id, final String targetId)
            throws ConfigCandidateException {
        final Locale locale = ess.getI18n().getCurrentLocale();
        final File folder = new File(ess.getDataFolder(), "messages");
        //noinspection ResultOfMethodCallIgnored
        folder.mkdirs();
        final File file = new File(folder, "messages_" + locale + ".properties");
        if (!file.isFile()) {
            seedFromJar(file, locale);
        }
        final byte[] original;
        final List<String> lines;
        try {
            original = Files.readAllBytes(file.toPath());
            lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        } catch (final IOException unreadable) {
            throw new ConfigCandidateException(ConfigProblem.of(file, null, "a readable file", unreadable.getMessage()));
        }
        final Map<String, String> values = new LinkedHashMap<>();
        for (final String line : lines) {
            final int split = separator(line);
            if (split > 0) {
                values.put(line.substring(0, split).trim(), line.substring(split + 1));
            }
        }
        return new PropertiesDocument(id, targetId, file, original, new ArrayList<>(lines), values);
    }

    private static void seedFromJar(final File file, final Locale locale) {
        final String[] candidates = {"messages_" + locale + ".properties", "messages_" + locale.getLanguage() + ".properties",
            "messages_en.properties", "messages.properties"};
        for (final String candidate : candidates) {
            try (InputStream in = PropertiesDocument.class.getResourceAsStream('/' + candidate)) {
                if (in == null) {
                    continue;
                }
                Files.write(file.toPath(), readAll(in));
                return;
            } catch (final IOException unwritable) {
                return;
            }
        }
    }

    private static byte[] readAll(final InputStream in) throws IOException {
        final byte[] buffer = new byte[8192];
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        int read = in.read(buffer);
        while (read > 0) {
            out.write(buffer, 0, read);
            read = in.read(buffer);
        }
        return out.toByteArray();
    }

    @Override
    public List<String> paths() {
        final List<String> keys = new ArrayList<>(this.values.keySet());
        Collections.sort(keys);
        return keys;
    }

    @Override
    public boolean isList(final String path) {
        return false;
    }

    @Override
    public List<String> entries(final String path) {
        return Collections.emptyList();
    }

    @Override
    public String value(final String path) {
        final String value = this.values.get(path);
        return value == null ? "" : value;
    }

    @Override
    public void setValue(final String path, final String text) {
        this.values.put(path, text == null ? "" : text);
        this.touched();
    }

    @Override
    public void addEntry(final String path, final String text) {
        throw new UnsupportedOperationException("a message bundle is a map of keys, not a list");
    }

    @Override
    public void setEntry(final String path, final int index, final String text) {
        throw new UnsupportedOperationException("a message bundle is a map of keys, not a list");
    }

    @Override
    public void removeEntry(final String path, final int index) {
        throw new UnsupportedOperationException("a message bundle is a map of keys, not a list");
    }

    @Override
    protected void write() throws IOException {
        final List<String> out = new ArrayList<>();
        final Map<String, String> remaining = new LinkedHashMap<>(this.values);
        for (final String line : this.lines) {
            final int split = separator(line);
            if (split <= 0) {
                out.add(line);
                continue;
            }
            final String key = line.substring(0, split).trim();
            final String value = remaining.remove(key);
            out.add(value == null ? line : key + '=' + value);
        }
        for (final Map.Entry<String, String> entry : remaining.entrySet()) {
            out.add(entry.getKey() + '=' + entry.getValue());
        }
        Files.write(this.file().toPath(), out, StandardCharsets.UTF_8);
    }

    /**
     * Returns where the key ends in one properties line, or -1 for a comment or a blank line.
     *
     * @param line one line of the file
     * @return the index of the separator
     */
    private static int separator(final String line) {
        final String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
            return -1;
        }
        for (int index = 0; index < line.length(); index++) {
            final char character = line.charAt(index);
            if (character == '\\') {
                index++;
                continue;
            }
            if (character == '=' || character == ':') {
                return index;
            }
        }
        return -1;
    }
}
