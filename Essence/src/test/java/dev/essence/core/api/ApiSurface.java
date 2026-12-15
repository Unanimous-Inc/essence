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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Turns one compiled class into the sorted, line-per-member description that the API surface manifests
 * are made of.
 *
 * <p>A manifest line has four pipe-separated fields, {@code kind|owner|member|detail}, so that a diff of
 * two manifests reads as a list of individual members rather than as a rewritten file. Only the members
 * a plugin could compile against are described: {@code public} and {@code protected} ones.
 * Compiler-generated members (synthetic fields and methods, bridge methods) are skipped, and so are
 * exceptions no caller has to handle — declaring a {@code RuntimeException} is not a
 * source-compatibility constraint, and pinning it would fail a change no plugin can notice.
 *
 * <p>Types are written as {@link Type#getTypeName()} reports them, so a change from {@code List<String>}
 * to {@code List<Integer>} shows up even though the erasure is unchanged: the erasure is what breaks a
 * binary and the type argument is what breaks a source compile, and this file is meant to catch both.
 * Generic type variables are left as declared, which is why a method that merely renames its type
 * parameter does not appear as a change.
 */
public final class ApiSurface {

    /** Prefixes of the types a plugin resolves against its own server jar rather than against Essence. */
    private static final Set<String> EXTERNAL_PREFIXES = new LinkedHashSet<>(java.util.Arrays.asList(
            "java.", "javax.", "org.bukkit.", "org.jetbrains.", "com.google.", "net.kyori.", "net.milkbowl.",
            "org.spongepowered.", "io.papermc.", "com.maxmind.", "net.luckperms.", "me.clip.", "dev.essence.temp."));

    private ApiSurface() {
    }

    /**
     * Describes the declared public and protected members of one type.
     *
     * @param type the type to describe
     * @return the manifest lines for this type, sorted
     */
    public static List<String> describe(final Class<?> type) {
        final List<String> entries = new ArrayList<>();
        entries.add("type|" + type.getName() + "||" + kindOf(type) + modifiersOf(type.getModifiers()));

        final Type superclass = type.getGenericSuperclass();
        if (superclass != null) {
            entries.add("super|" + type.getName() + "|" + superclass.getTypeName() + "|extends");
        }
        for (final Type implemented : type.getGenericInterfaces()) {
            entries.add("iface|" + type.getName() + "|" + implemented.getTypeName() + "|implements");
        }
        for (final Field field : type.getDeclaredFields()) {
            if (field.isSynthetic() || !isExported(field.getModifiers())) {
                continue;
            }
            entries.add("field|" + type.getName() + "|" + field.getName() + "|"
                    + field.getGenericType().getTypeName() + modifiersOf(field.getModifiers()));
        }
        for (final Constructor<?> constructor : type.getDeclaredConstructors()) {
            if (constructor.isSynthetic() || !isExported(constructor.getModifiers())) {
                continue;
            }
            entries.add("ctor|" + type.getName() + "|" + constructor.getName() + "|"
                    + parametersOf(constructor) + modifiersOf(constructor.getModifiers()) + throwsOf(constructor));
        }
        for (final Method method : type.getDeclaredMethods()) {
            if (method.isSynthetic() || method.isBridge() || !isExported(method.getModifiers())) {
                continue;
            }
            entries.add("method|" + type.getName() + "|" + method.getName() + "|"
                    + parametersOf(method) + ":" + method.getGenericReturnType().getTypeName()
                    + modifiersOf(method.getModifiers()) + throwsOf(method));
        }
        Collections.sort(entries);
        return entries;
    }

    /**
     * Answers whether a live member is one that a consumer has to implement, and therefore whether
     * adding it to an already-published type breaks the plugins that implement that type.
     *
     * <p>An interface method with a body is not abstract and not a break; neither is a {@code static}
     * one. A new abstract method on an abstract class has the same effect as a new abstract method on
     * an interface: every subclass that compiled before stops compiling.
     *
     * @param entry a manifest line
     * @return true for a method the consumer must implement
     */
    public static boolean isAbstractMember(final String entry) {
        return entry.startsWith("method|") && entry.contains(" abstract");
    }

    /**
     * Names the member a manifest line describes, for a failure message and for matching an accepted
     * deviation.
     *
     * @param entry a manifest line
     * @return the key, for example {@code dev.essence.core.Kits#removeKit}
     */
    public static String keyOf(final String entry) {
        final String[] parts = entry.split("\\|", -1);
        if (parts.length < 3) {
            return entry;
        }
        if (parts[0].equals("type")) {
            return parts[1];
        }
        if (parts[0].equals("super")) {
            return parts[1] + "#extends";
        }
        if (parts[0].equals("iface")) {
            return parts[1] + "#implements " + parts[2];
        }
        return parts[1] + "#" + parts[2];
    }

    /**
     * The owner of a manifest line.
     *
     * @param entry a manifest line
     * @return the fully qualified owner type, or an empty string
     */
    public static String ownerOf(final String entry) {
        final String[] parts = entry.split("\\|", -1);
        return parts.length > 1 ? parts[1] : "";
    }

    /**
     * The detail field of a manifest line, which is what a member's shape actually is.
     *
     * @param entry a manifest line
     * @return the detail, or an empty string
     */
    public static String detailOf(final String entry) {
        final String[] parts = entry.split("\\|", -1);
        return parts.length > 3 ? parts[3] : "";
    }

    /**
     * Every Essence type a set of manifest lines names, in signatures and in generic arguments, so that
     * the types the API hands to a plugin can be checked for reachability.
     *
     * <p>The JDK, Bukkit and shaded third-party types are dropped: a plugin resolves those against its
     * own server jar, not against Essence, so their state says nothing about this project.
     *
     * @param entries manifest lines
     * @return the sorted distinct type names
     */
    public static Set<String> referencedTypes(final List<String> entries) {
        final Set<String> referenced = new TreeSet<>();
        for (final String entry : entries) {
            for (final String candidate : entry.split("[|<>\\[\\]():, ]+")) {
                if (!candidate.startsWith("dev.essence.") || isExternal(candidate)) {
                    continue;
                }
                referenced.add(candidate);
            }
        }
        return referenced;
    }

    /**
     * Reads a checked-in manifest, dropping its comments and blank lines.
     *
     * @param resource the classpath path of the manifest, for example {@code /api-surface/official-api.txt}
     * @return the manifest lines
     * @throws IOException if the resource is missing or cannot be read
     */
    public static List<String> readManifest(final String resource) throws IOException {
        try (InputStream stream = ApiSurface.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IOException("missing API surface manifest on the test classpath: " + resource);
            }
            final BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            final List<String> lines = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                final String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    lines.add(trimmed);
                }
            }
            return lines;
        }
    }

    /**
     * Reads an accepted-deviation file: one {@code <owner>#<member>|<reason>} line per declared break.
     *
     * @param resource the classpath path of the file
     * @return the reasons, keyed by member
     * @throws IOException if the resource is missing, cannot be read, or has a line without a reason
     */
    public static Map<String, String> readAccepted(final String resource) throws IOException {
        final Map<String, String> accepted = new LinkedHashMap<>();
        for (final String line : readManifest(resource)) {
            final int separator = line.indexOf('|');
            if (separator < 1) {
                throw new IOException("an accepted break needs a reason after a '|': " + line);
            }
            accepted.put(line.substring(0, separator).trim(), line.substring(separator + 1).trim());
        }
        return accepted;
    }

    /**
     * Names the accepted reason that covers a member of the pinned manifest, if any.
     *
     * @param accepted the reasons keyed by member
     * @param entry    a pinned manifest line
     * @return the reason, or null when the member's shape is not declared as different
     */
    public static String acceptedReasonFor(final Map<String, String> accepted, final String entry) {
        final String key = keyOf(entry);
        if (accepted.containsKey(key)) {
            return accepted.get(key);
        }
        return null;
    }

    /**
     * Loads a type by name without initialising it.
     *
     * @param name the fully qualified binary name
     * @return the type
     * @throws ClassNotFoundException if the type is no longer on the classpath, which for a pinned type
     *                                means it was removed from the API
     */
    public static Class<?> load(final String name) throws ClassNotFoundException {
        return Class.forName(name, false, ApiSurface.class.getClassLoader());
    }

    private static boolean isExternal(final String typeName) {
        for (final String prefix : EXTERNAL_PREFIXES) {
            if (typeName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isExported(final int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    private static String kindOf(final Class<?> type) {
        if (type.isAnnotation()) {
            return "annotation";
        }
        if (type.isInterface()) {
            return "interface";
        }
        if (type.isEnum()) {
            return "enum";
        }
        return "class";
    }

    private static String modifiersOf(final int modifiers) {
        final StringBuilder text = new StringBuilder();
        appendIf(text, Modifier.isStatic(modifiers), " static");
        appendIf(text, Modifier.isAbstract(modifiers) && !Modifier.isInterface(modifiers), " abstract");
        appendIf(text, Modifier.isFinal(modifiers), " final");
        appendIf(text, Modifier.isProtected(modifiers), " protected");
        return text.toString();
    }

    private static void appendIf(final StringBuilder text, final boolean condition, final String token) {
        if (condition) {
            text.append(token);
        }
    }

    private static String parametersOf(final Executable executable) {
        final Type[] parameters = executable.getGenericParameterTypes();
        final String[] names = new String[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            names[i] = parameters[i].getTypeName();
        }
        return "(" + String.join(",", names) + ")";
    }

    private static String throwsOf(final Executable executable) {
        final Set<String> checked = new TreeSet<>();
        for (final Type thrown : executable.getGenericExceptionTypes()) {
            if (!(thrown instanceof Class)) {
                continue;
            }
            final Class<?> type = (Class<?>) thrown;
            if (!RuntimeException.class.isAssignableFrom(type) && !Error.class.isAssignableFrom(type)) {
                checked.add(type.getTypeName());
            }
        }
        return checked.isEmpty() ? "" : " throws " + String.join(",", checked);
    }
}
