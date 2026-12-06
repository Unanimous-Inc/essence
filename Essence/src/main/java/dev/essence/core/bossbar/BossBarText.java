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
package dev.essence.core.bossbar;

import org.bukkit.ChatColor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns plain text into a coloured title. Everything here is string work so it can be
 * tested without a server: the output is a legacy-coloured string, because that is the
 * one title format every supported server accepts.
 */
public final class BossBarText {

    public static final int MAX_LENGTH = 100;
    private static final char SECTION = ChatColor.COLOR_CHAR;
    private static final char[] LEGACY_CODES = "0123456789abcdef".toCharArray();
    private static final int[] LEGACY_RGB = {0x000000, 0x0000aa, 0x00aa00, 0x00aaaa, 0xaa0000, 0xaa00aa,
        0xaa5500, 0xaaaaaa, 0x555555, 0x5555ff, 0x55ff55, 0x55ffff, 0xff5555, 0xff55ff, 0xffff55, 0xffffff};

    private static final Map<String, int[]> PRESETS = new LinkedHashMap<>();

    static {
        PRESETS.put("fire", new int[] {0xff3b30, 0xff9500, 0xffd60a});
        PRESETS.put("ice", new int[] {0xe0f7ff, 0x7fd3ff, 0x2a6fff});
        PRESETS.put("sunset", new int[] {0xff5e62, 0xff9966, 0xffc371});
        PRESETS.put("ocean", new int[] {0x00c6ff, 0x0072ff});
        PRESETS.put("forest", new int[] {0x11998e, 0x38ef7d});
        PRESETS.put("royal", new int[] {0x7f00ff, 0xe100ff});
        PRESETS.put("gold", new int[] {0xf7971e, 0xffd200});
        PRESETS.put("toxic", new int[] {0xa8ff78, 0x78ffd6});
        PRESETS.put("silver", new int[] {0xf5f7fa, 0xc3cfe2});
    }

    private BossBarText() {
    }

    /** The names of the built-in gradients, in the order they are listed to players. */
    public static List<String> presets() {
        return Collections.unmodifiableList(new ArrayList<>(PRESETS.keySet()));
    }

    public static boolean isRainbow(final String spec) {
        return spec != null && "rainbow".equalsIgnoreCase(spec.trim());
    }

    /**
     * Reads a gradient: a preset name, or two or more {@code #rrggbb} stops separated by
     * colons. Returns null when the spec is neither, and for an empty spec.
     */
    public static Gradient parseGradient(final String spec) {
        if (spec == null) {
            return null;
        }
        final String trimmed = spec.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        final int[] preset = PRESETS.get(trimmed.toLowerCase(Locale.ENGLISH));
        if (preset != null) {
            return new Gradient(preset);
        }
        final String[] parts = trimmed.split(":");
        if (parts.length < 2) {
            return null;
        }
        final int[] stops = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            final Integer rgb = parseHex(parts[i]);
            if (rgb == null) {
                return null;
            }
            stops[i] = rgb;
        }
        return new Gradient(stops);
    }

    /** Colours every character along the gradient. A null gradient leaves the text plain. */
    public static String render(final String text, final Gradient gradient, final boolean hex) {
        final String plain = sanitize(text);
        if (gradient == null || plain.isEmpty()) {
            return plain;
        }
        final StringBuilder out = new StringBuilder();
        final int length = plain.length();
        for (int i = 0; i < length; i++) {
            final double position = length == 1 ? 0.0 : (double) i / (length - 1);
            appendColour(out, gradient.colourAt(position), hex);
            out.append(plain.charAt(i));
        }
        return out.toString();
    }

    /**
     * Colours every character by hue, starting at the given offset. Callers advance the
     * offset over time to make the bar move.
     */
    public static String renderRainbow(final String text, final double offset, final boolean hex) {
        final String plain = sanitize(text);
        if (plain.isEmpty()) {
            return plain;
        }
        final StringBuilder out = new StringBuilder();
        final int length = plain.length();
        for (int i = 0; i < length; i++) {
            final double hue = ((double) i / length + offset) % 1.0;
            appendColour(out, hsvToRgb(hue < 0 ? hue + 1.0 : hue), hex);
            out.append(plain.charAt(i));
        }
        return out.toString();
    }

    /** Drops colour codes a player may have typed and trims the text to the title limit. */
    public static String sanitize(final String text) {
        if (text == null) {
            return "";
        }
        // Remove whole colour and format codes first, then any section sign left over.
        final String stripped = text.replaceAll(SECTION + "[0-9a-fk-orx]", "").replace(String.valueOf(SECTION), "");
        return stripped.length() <= MAX_LENGTH ? stripped : stripped.substring(0, MAX_LENGTH);
    }

    private static void appendColour(final StringBuilder out, final int rgb, final boolean hex) {
        if (hex) {
            out.append(SECTION).append('x');
            for (final int channel : new int[] {(rgb >> 16) & 0xff, (rgb >> 8) & 0xff, rgb & 0xff}) {
                out.append(SECTION).append(Character.forDigit(channel >> 4, 16));
                out.append(SECTION).append(Character.forDigit(channel & 0xf, 16));
            }
            return;
        }
        out.append(SECTION).append(LEGACY_CODES[nearestLegacy(rgb)]);
    }

    private static int nearestLegacy(final int rgb) {
        final int red = (rgb >> 16) & 0xff;
        final int green = (rgb >> 8) & 0xff;
        final int blue = rgb & 0xff;
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < LEGACY_RGB.length; i++) {
            final int candidate = LEGACY_RGB[i];
            final int dr = red - ((candidate >> 16) & 0xff);
            final int dg = green - ((candidate >> 8) & 0xff);
            final int db = blue - (candidate & 0xff);
            final int distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    private static Integer parseHex(final String value) {
        final String trimmed = value.trim();
        if (trimmed.length() != 7 || trimmed.charAt(0) != '#') {
            return null;
        }
        try {
            return Integer.parseInt(trimmed.substring(1), 16);
        } catch (final NumberFormatException e) {
            return null;
        }
    }

    private static int hsvToRgb(final double hue) {
        final double scaled = hue * 6.0;
        final int sector = ((int) Math.floor(scaled)) % 6;
        final double fraction = scaled - Math.floor(scaled);
        final int value = 255;
        final int rising = (int) (value * fraction);
        final int falling = (int) (value * (1 - fraction));
        switch (sector) {
            case 0:
                return (value << 16) | (rising << 8);
            case 1:
                return (falling << 16) | (value << 8);
            case 2:
                return (value << 8) | rising;
            case 3:
                return (falling << 8) | value;
            case 4:
                return (rising << 16) | value;
            default:
                return (value << 16) | falling;
        }
    }

    /** A list of colour stops that text is spread across. */
    public static final class Gradient {
        private final int[] stops;

        public Gradient(final int[] stops) {
            this.stops = stops.clone();
        }

        public int[] getStops() {
            return stops.clone();
        }

        /** The colour at a position from 0 (first stop) to 1 (last stop). */
        public int colourAt(final double position) {
            if (stops.length == 1) {
                return stops[0];
            }
            final double clamped = Math.max(0.0, Math.min(1.0, position));
            final double scaled = clamped * (stops.length - 1);
            final int index = Math.min((int) Math.floor(scaled), stops.length - 2);
            final double fraction = scaled - index;
            final int from = stops[index];
            final int to = stops[index + 1];
            final int red = interpolate((from >> 16) & 0xff, (to >> 16) & 0xff, fraction);
            final int green = interpolate((from >> 8) & 0xff, (to >> 8) & 0xff, fraction);
            final int blue = interpolate(from & 0xff, to & 0xff, fraction);
            return (red << 16) | (green << 8) | blue;
        }

        private static int interpolate(final int from, final int to, final double fraction) {
            return (int) Math.round(from + (to - from) * fraction);
        }
    }
}
