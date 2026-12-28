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
package dev.essence.core.hud;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.User;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.placeholders.PlaceholderSupport;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The HUD manager: a per-player scoreboard sidebar, boss bar and tab list header/footer configured in {@code hud.yml}.
 *
 * <p>Each section is shown only to a player who holds its configured permission node and has not hidden it with
 * {@code /hud}. The repeating update task runs only while the {@code hud} module is enabled, and a refused write of a
 * player's toggle restores the previous state and throws before the command answers.</p>
 */
public final class Hud implements IConf {

    public static final String FILE_NAME = "hud.yml";
    public static final int DEFAULT_UPDATE_TICKS = 20;
    public static final String OBJECTIVE_NAME = "essence_hud";
    private static final String HEX_CHARS = "0123456789abcdef";

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Snapshot snapshot = Snapshot.empty();
    private volatile Map<UUID, Map<Section, Boolean>> prefs = Collections.emptyMap();
    private final Map<UUID, Board> boards = new HashMap<>();
    private final Map<UUID, Long> bossBarStarted = new HashMap<>();
    private final Object writeLock = new Object();
    private volatile boolean active;
    private BukkitTask task;

    /**
     * Loads the HUD settings from {@code hud.yml}, seeding the file from the bundled resource on first run.
     *
     * @param ess the plugin
     */
    public Hud(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/" + FILE_NAME);
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
        this.prefs = buildPrefs(this.config.getRootNode());
        reapply();
    }

    /**
     * Parses {@code hud.yml} into a candidate without touching the HUD being served.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root), buildPrefs(root));
    }

    /**
     * Makes a candidate this store already parsed the layout the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.snapshot;
        this.prefs = candidate.prefs;
        reapply();
        if (this.active) {
            stopTask();
            startTask();
        }
        return counts;
    }

    private static Snapshot build(final CommentedConfigurationNode root) {
        final List<Profile> profiles = new ArrayList<>();
        final CommentedConfigurationNode scoreboards = root.node("scoreboards");
        for (final String key : ConfigurateUtil.getKeys(scoreboards)) {
            final CommentedConfigurationNode node = scoreboards.node(key);
            final String permission = node.node("permission").getString("");
            final String title = node.node("title").getString("&6&lEssence");
            final List<String> lines = stringList(node.node("lines"));
            profiles.add(new Profile(key, permission == null ? "" : permission,
                    title == null ? "" : title, lines));
        }
        if (profiles.isEmpty()) {
            profiles.add(new Profile("default", "", "&6&lEssence",
                    Collections.singletonList("&7Player: &f%player_name%")));
        }
        final CommentedConfigurationNode boss = root.node("bossbar");
        final BossBarSettings bossBar = new BossBarSettings(
                boss.node("enabled").getBoolean(true),
                boss.node("permission").getString("essence.hud.bossbar"),
                boss.node("title").getString("&dWelcome, %player_name%!"),
                clampProgress(boss.node("progress").getDouble(1D)),
                boss.node("colour").getString("purple"),
                Math.max(0, boss.node("duration-seconds").getInt(0)));
        final CommentedConfigurationNode tab = root.node("tablist");
        final TabListSettings tabList = new TabListSettings(
                tab.node("enabled").getBoolean(true),
                tab.node("permission").getString("essence.hud.tablist"),
                stringList(tab.node("header")),
                stringList(tab.node("footer")));
        return new Snapshot(Math.max(1, root.node("update-ticks").getInt(DEFAULT_UPDATE_TICKS)),
                root.node("scoreboard-enabled").getBoolean(true),
                Collections.unmodifiableList(profiles), bossBar, tabList);
    }

    private static List<String> stringList(final CommentedConfigurationNode node) {
        try {
            final List<String> list = node.getList(String.class);
            return list == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(list));
        } catch (final ConfigurateException unreadable) {
            return Collections.emptyList();
        }
    }

    private static double clampProgress(final double value) {
        return Math.max(0D, Math.min(1D, value));
    }

    private static Map<UUID, Map<Section, Boolean>> buildPrefs(final CommentedConfigurationNode root) {
        final Map<UUID, Map<Section, Boolean>> parsed = new HashMap<>();
        final CommentedConfigurationNode players = root.node("players");
        for (final String key : ConfigurateUtil.getKeys(players)) {
            final UUID id;
            try {
                id = UUID.fromString(key);
            } catch (final IllegalArgumentException notAUuid) {
                continue;
            }
            final CommentedConfigurationNode node = players.node(key);
            final Map<Section, Boolean> sections = new EnumMap<>(Section.class);
            for (final Section section : Section.values()) {
                sections.put(section, node.node(section.key()).getBoolean(true));
            }
            parsed.put(id, sections);
        }
        return Collections.unmodifiableMap(parsed);
    }

    /**
     * The HUD sections a player may toggle.
     */
    public enum Section {
        SCOREBOARD("scoreboard"),
        BOSSBAR("bossbar"),
        TABLIST("tablist");

        private final String key;

        Section(final String key) {
            this.key = key;
        }

        /** The lowercase config key and command name. */
        public String key() {
            return this.key;
        }

        /**
         * The section under a command argument, or null when it names none.
         *
         * @param input the argument
         * @return the section, or null
         */
        public static Section fromName(final String input) {
            if (input == null) {
                return null;
            }
            final String lower = input.toLowerCase(Locale.ENGLISH);
            for (final Section section : values()) {
                if (section.key.equals(lower)) {
                    return section;
                }
            }
            return null;
        }
    }

    /**
     * Whether the module is switched on and the update task is running.
     *
     * @return true while the HUD module is active
     */
    public boolean isActive() {
        return this.active && this.task != null && !this.task.isCancelled();
    }

    boolean isTaskRunning() {
        return this.task != null && !this.task.isCancelled();
    }

    /**
     * Starts or stops the repeating update task with the {@code hud} module toggle, clearing every displayed HUD when
     * the module goes off.
     *
     * @param enabled whether the module is enabled
     */
    public void setTaskActive(final boolean enabled) {
        if (this.active == enabled) {
            return;
        }
        this.active = enabled;
        if (enabled) {
            applyAll();
            startTask();
        } else {
            stopTask();
            clearAll();
        }
    }

    private void startTask() {
        if (this.task != null && !this.task.isCancelled()) {
            return;
        }
        final long ticks = this.snapshot.updateTicks;
        this.task = Bukkit.getScheduler().runTaskTimer(this.ess, new Runnable() {
            @Override
            public void run() {
                applyAll();
            }
        }, ticks, ticks);
    }

    private void stopTask() {
        if (this.task != null) {
            this.task.cancel();
            this.task = null;
        }
    }

    private void reapply() {
        if (this.active) {
            applyAll();
        }
    }

    private void applyAll() {
        for (final Player player : Bukkit.getOnlinePlayers()) {
            apply(player);
        }
    }

    /**
     * Renders every section for one player from the current settings.
     *
     * @param player the player
     */
    public void apply(final Player player) {
        if (player == null || !this.active) {
            return;
        }
        applyScoreboard(player);
        applyBossBar(player);
        applyTabList(player);
    }

    /**
     * Forgets a player's live HUD state when they leave.
     *
     * @param player the player who left
     */
    public void forget(final Player player) {
        if (player == null) {
            return;
        }
        final UUID id = player.getUniqueId();
        this.boards.remove(id);
        this.bossBarStarted.remove(id);
        HudBars.hide(id);
    }

    /**
     * Whether a section is currently visible to a player: active, allowed by the section permission and not hidden by
     * their own {@code /hud} toggle.
     *
     * @param player the player
     * @param section the section
     * @return true when the section should be shown
     */
    public boolean visible(final Player player, final Section section) {
        if (!this.active || player == null || section == null) {
            return false;
        }
        if (!preference(player.getUniqueId(), section)) {
            return false;
        }
        if (section == Section.SCOREBOARD) {
            return this.snapshot.scoreboardsEnabled && selectedProfile(player) != null;
        }
        if (section == Section.BOSSBAR) {
            return this.snapshot.bossBar.enabled
                    && permissionAllows(player, this.snapshot.bossBar.permission);
        }
        return this.snapshot.tabList.enabled
                && permissionAllows(player, this.snapshot.tabList.permission);
    }

    /**
     * Whether the player's own toggle for a section is on.
     *
     * @param id the player's UUID
     * @param section the section
     * @return true when not hidden
     */
    public boolean preference(final UUID id, final Section section) {
        final Map<Section, Boolean> stored = this.prefs.get(id);
        if (stored == null) {
            return true;
        }
        final Boolean value = stored.get(section);
        return value == null || value;
    }

    /**
     * Whether any section is currently visible to a player.
     *
     * @param player the player
     * @return true when at least one section shows
     */
    public boolean anyVisible(final Player player) {
        for (final Section section : Section.values()) {
            if (visible(player, section)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Stores one section toggle for a player, writing the file before the new choice is served.
     *
     * @param id the player's UUID
     * @param section the section to toggle
     * @param enabled whether it should be shown
     * @throws IllegalStateException when {@code hud.yml} refuses the write
     */
    public void setSection(final UUID id, final Section section, final boolean enabled) {
        final Map<Section, Boolean> next = new EnumMap<>(Section.class);
        for (final Section each : Section.values()) {
            next.put(each, preference(id, each));
        }
        next.put(section, enabled);
        store(id, next);
        if (section == Section.BOSSBAR) {
            this.bossBarStarted.remove(id);
        }
    }

    /**
     * Stores all three toggles for a player, writing the file before the new choice is served.
     *
     * @param id the player's UUID
     * @param enabled whether every section should be shown
     * @throws IllegalStateException when {@code hud.yml} refuses the write
     */
    public void setAll(final UUID id, final boolean enabled) {
        final Map<Section, Boolean> next = new EnumMap<>(Section.class);
        for (final Section each : Section.values()) {
            next.put(each, enabled);
        }
        store(id, next);
        this.bossBarStarted.remove(id);
    }

    private void store(final UUID id, final Map<Section, Boolean> next) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = this.config.getRootNode().copy();
            try {
                final CommentedConfigurationNode node = this.config.getRootNode().node("players").node(id.toString());
                for (final Section section : Section.values()) {
                    node.node(section.key()).set(Boolean.valueOf(next.get(section)));
                }
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                this.config.getRootNode().from(stored);
                throw new IllegalStateException("hud.yml refused the write: " + refused.getMessage(), refused);
            }
            final Map<UUID, Map<Section, Boolean>> updated = new HashMap<>(this.prefs);
            updated.put(id, Collections.unmodifiableMap(next));
            this.prefs = Collections.unmodifiableMap(updated);
        }
    }

    private static boolean permissionAllows(final Player player, final String permission) {
        return permission == null || permission.trim().isEmpty() || player.hasPermission(permission.trim());
    }

    private Profile selectedProfile(final Player player) {
        for (final Profile profile : this.snapshot.profiles) {
            if (permissionAllows(player, profile.permission)) {
                return profile;
            }
        }
        return null;
    }

    private void applyScoreboard(final Player player) {
        final Profile profile = selectedProfile(player);
        if (!this.active || !this.snapshot.scoreboardsEnabled || profile == null
                || !preference(player.getUniqueId(), Section.SCOREBOARD)) {
            clearScoreboard(player);
            return;
        }
        final String title = render(player, profile.title);
        final List<String> lines = render(player, profile.lines);
        Board board = this.boards.get(player.getUniqueId());
        if (board == null || player.getScoreboard() != board.scoreboard) {
            board = newBoard(title, lines);
            this.boards.put(player.getUniqueId(), board);
            player.setScoreboard(board.scoreboard);
        } else {
            updateBoard(board, title, lines);
        }
    }

    private static Board newBoard(final String title, final List<String> lines) {
        final Scoreboard scoreboard = Bukkit.getScoreboardManager().getNewScoreboard();
        final Objective objective = scoreboard.registerNewObjective(OBJECTIVE_NAME, "dummy", title);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        final Board board = new Board(scoreboard, objective);
        updateBoard(board, title, lines);
        return board;
    }

    private static void updateBoard(final Board board, final String title, final List<String> lines) {
        board.objective.setDisplayName(title);
        for (final String entry : new ArrayList<>(board.scoreboard.getEntries())) {
            board.scoreboard.resetScores(entry);
        }
        for (final Team team : new ArrayList<>(board.scoreboard.getTeams())) {
            team.unregister();
        }
        final int count = lines.size();
        for (int i = 0; i < count; i++) {
            final String entry = entryFor(i);
            final Team team = board.scoreboard.registerNewTeam("hud_" + i);
            team.addEntry(entry);
            team.setPrefix(lines.get(i));
            board.objective.getScore(entry).setScore(count - i);
        }
    }

    private static String entryFor(final int index) {
        final char first = HEX_CHARS.charAt((index / 16) % 16);
        final char second = HEX_CHARS.charAt(index % 16);
        return ChatColor.getByChar(first).toString() + ChatColor.getByChar(second).toString()
                + ChatColor.RESET.toString();
    }

    private void clearScoreboard(final Player player) {
        if (this.boards.remove(player.getUniqueId()) == null) {
            return;
        }
        if (Bukkit.getScoreboardManager() != null) {
            player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
    }

    private void applyBossBar(final Player player) {
        final UUID id = player.getUniqueId();
        final BossBarSettings settings = this.snapshot.bossBar;
        if (!settings.enabled || !preference(id, Section.BOSSBAR)
                || !permissionAllows(player, settings.permission)) {
            this.bossBarStarted.remove(id);
            HudBars.hide(id);
            return;
        }
        final long now = System.currentTimeMillis();
        Long started = this.bossBarStarted.get(id);
        if (started == null) {
            started = Long.valueOf(now);
            this.bossBarStarted.put(id, started);
        }
        if (settings.durationSeconds > 0 && now - started.longValue() >= settings.durationSeconds * 1000L) {
            HudBars.hide(id);
            return;
        }
        HudBars.show(id, player, render(player, settings.title), settings.progress, settings.colour);
    }

    private void applyTabList(final Player player) {
        final TabListSettings settings = this.snapshot.tabList;
        if (!settings.enabled || !preference(player.getUniqueId(), Section.TABLIST)
                || !permissionAllows(player, settings.permission)) {
            HudTabs.clear(player);
            return;
        }
        final String header = render(player, String.join("\n", settings.header));
        final String footer = render(player, String.join("\n", settings.footer));
        HudTabs.set(player, header, footer);
    }

    private void clearAll() {
        for (final Player player : Bukkit.getOnlinePlayers()) {
            clearScoreboard(player);
            HudBars.hide(player.getUniqueId());
            HudTabs.clear(player);
        }
        this.boards.clear();
        this.bossBarStarted.clear();
        HudBars.clear();
    }

    /**
     * Renders one configured line for a player: built-in placeholders, PlaceholderAPI when installed, then colour
     * codes.
     *
     * @param player the player the line is rendered for
     * @param line the configured line
     * @return the rendered line
     */
    public String render(final Player player, final String line) {
        if (line == null) {
            return "";
        }
        String text = line;
        if (player != null && text.indexOf('%') >= 0) {
            final String balance = balance(player);
            text = text.replace("%player_name%", player.getName())
                    .replace("%player_displayname%", ChatColor.stripColor(player.getDisplayName()))
                    .replace("%player_world%", player.getWorld().getName())
                    .replace("%online%", String.valueOf(Bukkit.getOnlinePlayers().size()))
                    .replace("%max_players%", String.valueOf(Bukkit.getMaxPlayers()))
                    .replace("%essence_balance%", balance);
            if (PlaceholderSupport.isAvailable()) {
                text = PlaceholderSupport.setPlaceholders(player, text);
            }
        }
        return FormatUtil.replaceFormat(text);
    }

    private String balance(final Player player) {
        final User user = this.ess.getUser(player.getUniqueId());
        return user == null ? "0" : user.getMoney().toPlainString();
    }

    private List<String> render(final Player player, final List<String> lines) {
        final List<String> rendered = new ArrayList<>();
        for (final String line : lines) {
            rendered.add(render(player, line));
        }
        return rendered;
    }

    List<String> sidebarLines(final Player player) {
        final Profile profile = selectedProfile(player);
        return profile == null ? Collections.emptyList() : render(player, profile.lines);
    }

    String sidebarTitle(final Player player) {
        final Profile profile = selectedProfile(player);
        return profile == null ? "" : render(player, profile.title);
    }

    String bossBarTitle(final Player player) {
        return render(player, this.snapshot.bossBar.title);
    }

    boolean showingBossBar(final Player player) {
        return HudBars.isShown(player.getUniqueId());
    }

    /**
     * The live HUD configuration the plugin is serving, so the config screens read current values.
     *
     * @return the loaded HUD configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    /**
     * The ticks between two HUD refreshes, from {@code update-ticks}.
     *
     * @return the update interval in ticks
     */
    public int updateTicks() {
        return this.snapshot.updateTicks;
    }

    /**
     * Whether the scoreboard sidebar is enabled in {@code hud.yml}.
     *
     * @return true when scoreboard layouts are shown
     */
    public boolean scoreboardsEnabled() {
        return this.snapshot.scoreboardsEnabled;
    }

    /**
     * Whether the HUD boss bar is enabled in {@code hud.yml}.
     *
     * @return true when the boss bar section is enabled
     */
    public boolean bossBarEnabled() {
        return this.snapshot.bossBar.enabled;
    }

    /**
     * Whether the HUD tab list is enabled in {@code hud.yml}.
     *
     * @return true when the tab list section is enabled
     */
    public boolean tabListEnabled() {
        return this.snapshot.tabList.enabled;
    }

    private static final class Board {
        private final Scoreboard scoreboard;
        private final Objective objective;

        private Board(final Scoreboard scoreboard, final Objective objective) {
            this.scoreboard = scoreboard;
            this.objective = objective;
        }
    }

    private static final class Snapshot {
        private final int updateTicks;
        private final boolean scoreboardsEnabled;
        private final List<Profile> profiles;
        private final BossBarSettings bossBar;
        private final TabListSettings tabList;

        private Snapshot(final int updateTicks, final boolean scoreboardsEnabled, final List<Profile> profiles,
                final BossBarSettings bossBar, final TabListSettings tabList) {
            this.updateTicks = updateTicks;
            this.scoreboardsEnabled = scoreboardsEnabled;
            this.profiles = profiles;
            this.bossBar = bossBar;
            this.tabList = tabList;
        }

        private static Snapshot empty() {
            return new Snapshot(DEFAULT_UPDATE_TICKS, true,
                    Collections.singletonList(new Profile("default", "", "&6&lEssence",
                            Collections.singletonList("&7Player: &f%player_name%"))),
                    new BossBarSettings(true, "essence.hud.bossbar", "&dWelcome, %player_name%!", 1D, "purple", 0),
                    new TabListSettings(true, "essence.hud.tablist", Collections.emptyList(), Collections.emptyList()));
        }
    }

    private static final class Profile {
        private final String id;
        private final String permission;
        private final String title;
        private final List<String> lines;

        private Profile(final String id, final String permission, final String title, final List<String> lines) {
            this.id = id;
            this.permission = permission;
            this.title = title;
            this.lines = lines;
        }
    }

    private static final class BossBarSettings {
        private final boolean enabled;
        private final String permission;
        private final String title;
        private final double progress;
        private final String colour;
        private final int durationSeconds;

        private BossBarSettings(final boolean enabled, final String permission, final String title,
                final double progress, final String colour, final int durationSeconds) {
            this.enabled = enabled;
            this.permission = permission;
            this.title = title;
            this.progress = progress;
            this.colour = colour == null ? "purple" : colour;
            this.durationSeconds = durationSeconds;
        }
    }

    private static final class TabListSettings {
        private final boolean enabled;
        private final String permission;
        private final List<String> header;
        private final List<String> footer;

        private TabListSettings(final boolean enabled, final String permission, final List<String> header,
                final List<String> footer) {
            this.enabled = enabled;
            this.permission = permission;
            this.header = header;
            this.footer = footer;
        }
    }

    /**
     * A parsed {@code hud.yml} waiting to be served.
     */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;
        private final Map<UUID, Map<Section, Boolean>> prefs;

        private Candidate(final CommentedConfigurationNode root, final Snapshot snapshot,
                final Map<UUID, Map<Section, Boolean>> prefs) {
            this.root = root;
            this.snapshot = snapshot;
            this.prefs = prefs;
        }
    }
}
