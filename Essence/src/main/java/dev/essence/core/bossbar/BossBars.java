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

import dev.essence.core.Essence;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.utils.VersionUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Owns the persistent boss bars: what they say, how they are coloured, and the live bars
 * in front of players. A bar stays until it is removed, across reloads and restarts.
 */
public final class BossBars implements dev.essence.core.IConf {

    public static final String DEFAULT_COLOUR = "purple";
    public static final String DEFAULT_STYLE = "solid";

    private static final long RAINBOW_PERIOD_TICKS = 2L;
    private static final double RAINBOW_STEP = 0.02;

    private final Essence ess;
    private final EssenceConfiguration config;
    private final Map<String, Bar> bars = new LinkedHashMap<>();
    private double rainbowOffset;
    private BukkitTask rainbowTask;

    public BossBars(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), "bossbars.yml"));
        reloadConfig();
        startRainbowTask();
    }

    /** Boss bars need the 1.9 boss bar API. */
    public static boolean isSupported() {
        return BossBarBridge.isAvailable();
    }

    /** Whether a bar fill colour name is one the server knows. */
    public static boolean isColour(final String name) {
        return BossBarBridge.isColour(name);
    }

    /** Whether a bar style name is one the server knows. */
    public static boolean isStyle(final String name) {
        return BossBarBridge.isStyle(name);
    }

    public static String colours() {
        return BossBarBridge.colours();
    }

    public static String styles() {
        return BossBarBridge.styles();
    }

    @Override
    public void reloadConfig() {
        synchronized (bars) {
            config.load();
            bars.clear();
            for (final String key : ConfigurateUtil.getKeys(config.getSection("bars"))) {
                final String text = config.getString("bars." + key + ".text", "");
                if (text.isEmpty()) {
                    continue;
                }
                bars.put(key(key), new Bar(key, text,
                        config.getString("bars." + key + ".gradient", ""),
                        config.getString("bars." + key + ".colour", DEFAULT_COLOUR),
                        config.getString("bars." + key + ".style", DEFAULT_STYLE)));
            }
        }
        if (isSupported()) {
            // A bar may have been deleted from the file, so start again from no live bars.
            BossBarBridge.clear();
        }
        applyAll();
    }

    public void set(final String id, final String text, final String gradient, final String colour, final String style) {
        final Bar bar = new Bar(id, BossBarText.sanitize(text), gradient, colour, style);
        checkStorable(bar);
        synchronized (bars) {
            bars.put(bar.getKey(), bar);
            save(bar);
        }
        apply(bar);
    }

    public Bar get(final String id) {
        if (id == null) {
            return null;
        }
        synchronized (bars) {
            return bars.get(key(id));
        }
    }

    /**
     * Removes a bar and returns whether anything was removed.
     *
     * <p>The configured key is matched case-insensitively: a hand-edited {@code bossbars.yml} may spell the bar
     * {@code Welcome:}, and the config path walk is case-sensitive, so removing a lowercased path would resolve to a
     * virtual node, remove nothing and let the save write the bar back.</p>
     */
    public boolean remove(final String id) {
        if (id == null) {
            return false;
        }
        final String barKey = key(id);
        synchronized (bars) {
            if (bars.get(barKey) == null || !ConfigurateUtil.removeChild(config.getSection("bars"), barKey)) {
                return false;
            }
            bars.remove(barKey);
            config.blockingSave();
        }
        if (isSupported()) {
            BossBarBridge.hide(barKey);
        }
        return true;
    }

    public List<Bar> list() {
        synchronized (bars) {
            return Collections.unmodifiableList(new ArrayList<>(bars.values()));
        }
    }

    /** Puts every bar in front of a player who just joined. */
    public void show(final Player player) {
        if (!isSupported()) {
            return;
        }
        for (final Bar bar : list()) {
            BossBarBridge.addPlayer(bar.getKey(), player);
        }
    }

    /** The title a bar currently shows, with its gradient applied. */
    public String title(final Bar bar) {
        final boolean hex = hexSupported();
        if (BossBarText.isRainbow(bar.getGradient())) {
            return BossBarText.renderRainbow(bar.getText(), rainbowOffset, hex);
        }
        return BossBarText.render(bar.getText(), BossBarText.parseGradient(bar.getGradient()), hex);
    }

    void tickRainbow() {
        if (!isSupported()) {
            return;
        }
        boolean any = false;
        for (final Bar bar : list()) {
            if (BossBarText.isRainbow(bar.getGradient())) {
                any = true;
                BossBarBridge.retitle(bar.getKey(), title(bar));
            }
        }
        if (any) {
            rainbowOffset = (rainbowOffset + RAINBOW_STEP) % 1.0;
        }
    }

    /**
     * Refuses a bar the plugin would not keep or would not render as written: reloadConfig()
     * drops a definition without text, and the renderer replaces a colour or style it does not
     * know, so storing either would leave bossbars.yml saying something the screen does not.
     * The render-time fallbacks stay for files edited by hand.
     */
    private static void checkStorable(final Bar bar) {
        if (bar.getText().trim().isEmpty()) {
            throw new IllegalArgumentException("boss bar " + bar.getId() + " needs text, or a reload will drop it");
        }
        // 1.8.8 has no boss bar API to check against, and no bars to show either.
        if (!isSupported()) {
            return;
        }
        if (!isColour(bar.getColour())) {
            throw new IllegalArgumentException("boss bar " + bar.getId() + " has an unknown colour: " + bar.getColour());
        }
        if (!isStyle(bar.getStyle())) {
            throw new IllegalArgumentException("boss bar " + bar.getId() + " has an unknown style: " + bar.getStyle());
        }
    }

    private void apply(final Bar bar) {
        if (!isSupported()) {
            return;
        }
        BossBarBridge.show(bar.getKey(), title(bar), bar.getColour(), bar.getStyle(), Bukkit.getOnlinePlayers());
    }

    private void applyAll() {
        for (final Bar bar : list()) {
            apply(bar);
        }
    }

    private void save(final Bar bar) {
        final String base = "bars." + bar.getKey();
        config.setProperty(base + ".text", bar.getText());
        config.setProperty(base + ".gradient", bar.getGradient());
        config.setProperty(base + ".colour", bar.getColour());
        config.setProperty(base + ".style", bar.getStyle());
        config.blockingSave();
    }

    private void startRainbowTask() {
        if (rainbowTask != null) {
            return;
        }
        rainbowTask = Bukkit.getScheduler().runTaskTimer(ess, new Runnable() {
            @Override
            public void run() {
                tickRainbow();
            }
        }, RAINBOW_PERIOD_TICKS, RAINBOW_PERIOD_TICKS);
    }

    private static boolean hexSupported() {
        return !VersionUtil.getServerBukkitVersion().isLowerThan(VersionUtil.v1_16_1_R01);
    }

    /**
     * Whether an id can be a config key the loader reads back. The store writes {@code bars.<id>}, so a dot
     * makes a nested path and the loader, which reads direct children of {@code bars} only, skips it: the bar
     * reports success and is gone at the next reload. A space, a percent or an empty id is no key at all.
     *
     * @param id the id as it was typed
     * @return true when {@code bars.<id>} is a key the loader reads as one bar
     */
    public static boolean isStorableId(final String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            final char c = id.charAt(i);
            final boolean plain = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-';
            if (!plain) {
                return false;
            }
        }
        return true;
    }

    private static String key(final String id) {
        return id.toLowerCase(Locale.ENGLISH);
    }

    /** One bar as it is stored and shown. */
    public static final class Bar {
        private final String id;
        private final String key;
        private final String text;
        private final String gradient;
        private final String colour;
        private final String style;

        private Bar(final String id, final String text, final String gradient, final String colour, final String style) {
            this.id = id;
            this.key = BossBars.key(id);
            this.text = text;
            this.gradient = gradient == null ? "" : gradient;
            this.colour = colour == null || colour.isEmpty() ? DEFAULT_COLOUR : colour;
            this.style = style == null || style.isEmpty() ? DEFAULT_STYLE : style;
        }

        public String getId() {
            return id;
        }

        public String getKey() {
            return key;
        }

        public String getText() {
            return text;
        }

        public String getGradient() {
            return gradient;
        }

        public String getColour() {
            return colour;
        }

        public String getStyle() {
            return style;
        }
    }
}
