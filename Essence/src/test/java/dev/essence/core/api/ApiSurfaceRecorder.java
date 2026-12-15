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
package dev.essence.core.api;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Writes an API surface manifest from a compiled tree.
 *
 * <p>This is the only supported way to produce the files under
 * {@code Essence/src/test/resources/api-surface/}, because a manifest typed by hand pins what somebody
 * believed the code did rather than what it does. Run it from Gradle:
 * {@code ./gradlew :Essence:recordApiSurface recordIncidentalApiSurface} rewrites the manifests from the
 * tree that is checked out.
 *
 * <p>The manifests that ship in this repository were recorded from a checkout of tag {@code v1.0.4}, not
 * from whatever {@code main} was on the day they were added: the point of the pin is the released
 * surface. Recording them here is what verifies that claim, and {@code docs/API.md} documents the steps.
 */
public final class ApiSurfaceRecorder {

    private static final String USAGE = "usage: ApiSurfaceRecorder --classes <dir> [--package <prefix>]..."
            + " [--type <fqn>]... --out <file> [--referenced-out <file>] [--header <line>]...";

    private ApiSurfaceRecorder() {
    }

    /**
     * Entry point.
     *
     * @param args {@code --classes}, {@code --out}, and optionally {@code --package}, {@code --type},
     *             {@code --referenced-out} and {@code --header}, each followed by its value
     * @throws IOException if the classes directory cannot be read or a manifest cannot be written
     * @throws ClassNotFoundException if a class file in the tree cannot be loaded
     */
    public static void main(final String[] args) throws IOException, ClassNotFoundException {
        Path classes = null;
        Path out = null;
        Path referencedOut = null;
        final List<String> packages = new ArrayList<>();
        final List<String> types = new ArrayList<>();
        final List<String> headers = new ArrayList<>();
        for (int i = 0; i < args.length; i += 2) {
            if (i + 1 >= args.length) {
                throw new IllegalArgumentException(USAGE);
            }
            final String value = args[i + 1];
            if (args[i].equals("--classes")) {
                classes = Paths.get(value);
            } else if (args[i].equals("--out")) {
                out = Paths.get(value);
            } else if (args[i].equals("--referenced-out")) {
                referencedOut = Paths.get(value);
            } else if (args[i].equals("--package")) {
                packages.add(value);
            } else if (args[i].equals("--type")) {
                types.add(value);
            } else if (args[i].equals("--header")) {
                headers.add(value);
            } else {
                throw new IllegalArgumentException(USAGE);
            }
        }
        if (classes == null || out == null) {
            throw new IllegalArgumentException(USAGE);
        }

        final List<String> names = new ArrayList<>(types);
        names.addAll(classesIn(classes, packages));
        Collections.sort(names);
        final List<String> entries = new ArrayList<>();
        final List<String> skipped = new ArrayList<>();
        for (final String name : new TreeSet<>(names)) {
            try {
                final Class<?> type = ApiSurface.load(name);
                if (!Modifier.isPublic(type.getModifiers())) {
                    continue;
                }
                entries.addAll(ApiSurface.describe(type));
            } catch (final ClassNotFoundException | LinkageError unloadable) {
                skipped.add(name + " (" + unloadable.getMessage() + ")");
            }
        }
        Collections.sort(entries);
        if (!skipped.isEmpty()) {
            System.out.println("skipped " + skipped.size() + " types whose dependencies are not on the"
                    + " classpath: " + String.join(", ", skipped));
        }

        write(out, headers, entries);
        System.out.println("recorded " + entries.size() + " entries for " + new TreeSet<>(names).size()
                + " types into " + out);

        if (referencedOut != null) {
            write(referencedOut, headers, new ArrayList<>(ApiSurface.referencedTypes(entries)));
            System.out.println("recorded " + ApiSurface.referencedTypes(entries).size()
                    + " referenced types into " + referencedOut);
        }
    }

    private static void write(final Path out, final List<String> headers, final List<String> entries)
            throws IOException {
        final StringBuilder text = new StringBuilder();
        for (final String header : headers) {
            text.append("# ").append(header).append('\n');
        }
        for (final String entry : entries) {
            text.append(entry).append('\n');
        }
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.write(out, text.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> classesIn(final Path classes, final List<String> packages) throws IOException {
        if (packages.isEmpty()) {
            return Collections.emptyList();
        }
        try (Stream<Path> files = Files.walk(classes)) {
            return files
                    .filter(path -> path.getFileName().toString().endsWith(".class"))
                    .map(path -> classes.relativize(path).toString())
                    .map(name -> name.substring(0, name.length() - ".class".length()).replace('/', '.'))
                    .filter(name -> !name.endsWith("package-info") && !name.endsWith("module-info"))
                    .filter(name -> packages.stream().anyMatch(prefix ->
                            name.equals(prefix) || name.startsWith(prefix + ".")))
                    .collect(Collectors.toList());
        }
    }

}
