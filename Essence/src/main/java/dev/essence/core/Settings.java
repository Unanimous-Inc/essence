package dev.essence.core;

import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.api.IItemDb;
import dev.essence.core.commands.IEssenceCommand;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigNodes;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.perm.PermissionNumbers;
import dev.essence.core.signs.EssenceSign;
import dev.essence.core.signs.Signs;
import dev.essence.core.textreader.IText;
import dev.essence.core.textreader.SimpleTextInput;
import dev.essence.core.utils.EnumUtil;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.LocationUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.provider.KnownCommandsProvider;
import dev.essence.legacy.provider.SyncCommandsProvider;
import dev.essence.api.v2.ChatType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.event.EventPriority;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static dev.essence.core.I18n.tlLiteral;

public class Settings implements dev.essence.legacy.api.ISettings {
    private static final BigDecimal DEFAULT_MAX_MONEY = new BigDecimal("10000000000000");
    private static final BigDecimal DEFAULT_MIN_MONEY = new BigDecimal("-10000000000000");
    private static final String DEFAULT_PRIMARY_COLOR = NamedTextColor.GOLD.toString();
    private static final String DEFAULT_SECONDARY_COLOR = NamedTextColor.RED.toString();
    private static final String HOME_LIMIT_NODE_PREFIX = "essence.homes.limit.";
    private static final String HOME_LIMIT_UNLIMITED_NODE = HOME_LIMIT_NODE_PREFIX + "unlimited";
    private static final String HOME_LIMIT_BYPASS_NODE = HOME_LIMIT_NODE_PREFIX + "bypass";
    private static final String LEGACY_HOME_LIMIT_UNLIMITED_NODE = "essence.sethome.multiple.unlimited";
    /**
     * The keys this class reads with {@code getList}; a scalar there reads as an empty list and loses the setting.
     * {@code spawn-on-join} is deliberately absent: it is read as either a list of groups or a boolean, and the shipped
     * config.yml sets it to {@code false}.
     */
    private static final List<String> LIST_KEYS = Arrays.asList(
            "afk-timeout-commands", "default-enabled-confirm-commands", "disabled-commands", "enabledSigns",
            "mute-commands", "nick-blacklist", "no-god-in-worlds", "overridden-commands", "player-commands",
            "selectors.deny", "selectors.other-plugins", "socialspy-commands", "unprotected-sign-names",
            "watched-config-files");
    /** The keys this class reads with {@code getSection}; a list or scalar there reads as an empty section. */
    private static final List<String> MAP_KEYS = Arrays.asList(
            "chat.world-aliases", "command-cooldowns", "command-costs", "kits", "list", "sell-multipliers",
            "sethome-multiple");
    private final transient EssenceConfiguration config;
    private final transient IEssence ess;
    private final transient AtomicInteger reloadCount = new AtomicInteger(0);
    private final ChatFormats chatFormats = new ChatFormats();
    private int chatRadius = 0;
    // #easteregg
    private char chatShout = '!';
    // #easteregg
    private char chatQuestion = '?';
    private boolean teleportSafety;
    private boolean forceDisableTeleportSafety;
    private Set<String> disabledCommands = new HashSet<>();
    private List<String> overriddenCommands = Collections.emptyList();
    private List<String> playerCommands = Collections.emptyList();
    private final transient Map<String, Command> disabledBukkitCommands = new HashMap<>();
    private Map<String, BigDecimal> commandCosts;
    private Set<String> socialSpyCommands = new HashSet<>();
    private Set<String> muteCommands = new HashSet<>();
    private String nicknamePrefix = "~";
    private String operatorColor = null;
    private List<Material> itemSpawnBl = new ArrayList<>();
    private List<EssenceSign> enabledSigns = new ArrayList<>();
    private boolean signsEnabled = false;
    private boolean warnOnBuildDisallow;
    private boolean debug = false;
    private boolean configDebug = false;
    // #easteregg
    private boolean economyDisabled = false;
    private BigDecimal maxMoney = DEFAULT_MAX_MONEY;
    private BigDecimal minMoney = DEFAULT_MIN_MONEY;
    private boolean economyLog = false;
    private boolean economyLogUUID = false;
    // #easteregg
    private boolean economyLogUpdate = false;
    private boolean changeDisplayName = true;
    private boolean changePlayerListName = false;
    private boolean prefixsuffixconfigured = false;
    private boolean addprefixsuffix = false;
    private boolean essenceChatActive = false;
    // #easteregg
    private boolean disablePrefix = false;
    // #easteregg
    private boolean disableSuffix = false;
    private boolean getFreezeAfkPlayers;
    private boolean cancelAfkOnMove;
    private boolean cancelAfkOnInteract;
    private boolean sleepIgnoresAfkPlayers;
    private String afkListName;
    private boolean isAfkListName;
    private boolean broadcastAfkMessage;
    private KeepInvPolicy vanishingItemPolicy;
    private KeepInvPolicy bindingItemPolicy;
    private Set<String> noGodWorlds = new HashSet<>();
    private boolean registerBackInListener;
    private boolean disableItemPickupWhileAfk;
    private long teleportInvulnerabilityTime;
    private boolean teleportInvulnerability;
    private long loginAttackDelay;
    private int signUsePerSecond;
    private int mailsPerMinute;
    // #easteregg
    private long economyLagWarning;
    // #easteregg
    private long permissionsLagWarning;
    private boolean allowSilentJoin;
    private String customJoinMessage;
    private boolean isCustomJoinMessage;
    private String customQuitMessage;
    private boolean isCustomQuitMessage;
    private String customNewUsernameMessage;
    private boolean isCustomNewUsernameMessage;
    private List<String> spawnOnJoinGroups;
    private Map<Pattern, Long> commandCooldowns;
    private boolean npcsInBalanceRanking = false;
    private NumberFormat currencyFormat;
    private List<EssenceSign> unprotectedSigns = Collections.emptyList();
    private List<String> defaultEnabledConfirmCommands;
    private TeleportWhenFreePolicy teleportWhenFreePolicy;
    /**
     * The files the plugin reloads by itself when they change on disk. Empty, which is the shipped value, means no
     * watcher is started at all.
     */
    private List<String> watchedConfigFiles = Collections.emptyList();
    private boolean isCompassTowardsHomePerm;
    private boolean isAllowWorldInBroadcastworld;
    private String itemDbType; // #EasterEgg - admins can manually switch items provider if they want
    private boolean allowOldIdSigns;
    private boolean isWaterSafe;
    private boolean isSafeUsermap;
    private boolean logCommandBlockCommands;
    private boolean logConsoleCommands;
    private Set<Predicate<String>> nickBlacklist;
    private boolean resetNickOnNameChange;
    private double maxProjectileSpeed;
    private boolean removeEffectsOnHeal;
    private Map<String, String> worldAliases;
    private String primaryColor = DEFAULT_PRIMARY_COLOR;
    private String secondaryColor = DEFAULT_SECONDARY_COLOR;
    private Set<String> multiplierPerms;
    private BigDecimal defaultMultiplier;
    private List<String> afkTimeoutCommands = Collections.emptyList();

    public Settings(final IEssence ess) {
        this.ess = ess;
        config = new EssenceConfiguration(new File(ess.getDataFolder(), "config.yml"), "/config.yml");
        reloadConfig();
    }

    @Override
    public File getConfigFile() {
        return config.getFile();
    }

    @Override
    public File getUnparseableConfigBackup() {
        return config.getUnparseableConfigBackup();
    }

    @Override
    public ConfigProblem getParseProblem() {
        return config.getParseProblem();
    }

    @Override
    public boolean getRespawnAtHome() {
        return config.getBoolean("respawn-at-home", false);
    }

    @Override
    public String getRandomSpawnLocation() {
        return config.getString("random-spawn-location", "none");
    }

    @Override
    public String getRandomRespawnLocation() {
        return config.getString("random-respawn-location", "none");
    }

    @Override
    public boolean isRespawnAtAnchor() {
        return config.getBoolean("respawn-at-anchor", false);
    }

    @Override
    public boolean getUpdateBedAtDaytime() {
        return config.getBoolean("update-bed-at-daytime", true);
    }

    @Override
    public Set<String> getMultipleHomes() {
        final CommentedConfigurationNode section = config.getSection("sethome-multiple");
        return section == null ? null : ConfigurateUtil.getKeys(section);
    }

    @Override
    public int getHomeLimit(final User user) {
        final Integer override = PermissionNumbers.highestNonNegativeInt(user, HOME_LIMIT_NODE_PREFIX);
        if (override != null) {
            return override;
        }

        int limit = 1;
        if (user.isAuthorized("essence.sethome.multiple")) {
            limit = getHomeLimit("default");
        }

        final Set<String> homeList = getMultipleHomes();
        if (homeList != null) {
            for (final String set : homeList) {
                if (user.isAuthorized("essence.sethome.multiple." + set) && limit < getHomeLimit(set)) {
                    limit = getHomeLimit(set);
                }
            }
        }
        return limit;
    }

    @Override
    public boolean hasUnlimitedHomes(final User user) {
        return user.isAuthorized(LEGACY_HOME_LIMIT_UNLIMITED_NODE)
                || user.isAuthorized(HOME_LIMIT_UNLIMITED_NODE)
                || user.isAuthorized(HOME_LIMIT_BYPASS_NODE);
    }

    @Override
    public int getHomeLimit(final String set) {
        return config.getInt("sethome-multiple." + set, config.getInt("sethome-multiple.default", 3));
    }

    private int _getChatRadius() {
        return config.getInt("chat.radius", config.getInt("chat-radius", 0));
    }

    @Override
    public int getChatRadius() {
        return chatRadius;
    }

    @Override
    public int getNearRadius() {
        return config.getInt("near-radius", 200);
    }

    private char _getChatShout() {
        return config.getString("chat.shout", "!").charAt(0);
    }

    @Override
    public char getChatShout() {
        return chatShout;
    }

    private char _getChatQuestion() {
        return config.getString("chat.question", "?").charAt(0);
    }

    @Override
    public char getChatQuestion() {
        return chatQuestion;
    }

    @Override
    public boolean isShoutDefault() {
        return config.getBoolean("chat.shout-default", false);
    }

    @Override
    public boolean isPersistShout() {
        return config.getBoolean("chat.persist-shout", false);
    }

    @Override
    public boolean isChatQuestionEnabled() {
        return config.getBoolean("chat.question-enabled", true);
    }

    @Override
    public boolean isUsePaperChatEvent() {
        return config.getBoolean("chat.paper-chat-events", true);
    }

    public boolean _isTeleportSafetyEnabled() {
        return config.getBoolean("teleport-safety", true);
    }

    @Override
    public boolean isTeleportSafetyEnabled() {
        return teleportSafety;
    }

    private boolean _isForceDisableTeleportSafety() {
        return config.getBoolean("force-disable-teleport-safety", false);
    }

    @Override
    public boolean isForceDisableTeleportSafety() {
        return forceDisableTeleportSafety;
    }

    @Override
    public boolean isAlwaysTeleportSafety() {
        return config.getBoolean("force-safe-teleport-location", false);
    }

    @Override
    public boolean isConsiderWorldHeightForTeleportSafety() {
        return config.getBoolean("consider-world-height-for-teleport-safety", false);
    }

    @Override
    public boolean isTeleportPassengerDismount() {
        return config.getBoolean("teleport-passenger-dismount", true);
    }

    @Override
    public boolean isForcePassengerTeleport() {
        return config.getBoolean("force-passenger-teleportation", false);
    }

    @Override
    public double getTeleportDelay() {
        return config.getDouble("teleport-delay", 0);
    }

    @Override
    public int getOversizedStackSize() {
        return config.getInt("oversized-stacksize", 64);
    }

    @Override
    public int getDefaultStackSize() {
        return config.getInt("default-stack-size", -1);
    }

    @Override
    public BigDecimal getStartingBalance() {
        return config.getBigDecimal("starting-balance", BigDecimal.ZERO);
    }

    @Override
    public boolean isCommandDisabled(final IEssenceCommand cmd) {
        return isCommandDisabled(cmd.getName());
    }

    @Override
    public boolean isCommandDisabled(final String label) {
        // Essence fixes upstream #6242: command labels are case-insensitive in Bukkit.
        return disabledCommands.contains(label.toLowerCase(Locale.ENGLISH));
    }

    @Override
    public Set<String> getDisabledCommands() {
        return disabledCommands;
    }

    @Override
    public boolean isVerboseCommandUsages() {
        return config.getBoolean("verbose-command-usages", true);
    }

    private void _addAlternativeCommand(final String label, final Command current) {
        final KnownCommandsProvider knownCommandsProvider = ess.provider(KnownCommandsProvider.class);

        Command cmd = ess.getAlternativeCommandsHandler().getAlternative(label);
        if (cmd == null) {
            for (final Map.Entry<String, Command> entry : knownCommandsProvider.getKnownCommands().entrySet()) {
                final String[] split = entry.getKey().split(":");
                if (entry.getValue() != current && split[split.length - 1].equals(label)) {
                    cmd = entry.getValue();
                    break;
                }
            }
        }

        if (cmd != null) {
            knownCommandsProvider.getKnownCommands().put(label, cmd);
        }
    }

    private Set<String> _getDisabledCommands() {
        final Set<String> disCommands = new HashSet<>();
        for (final String c : config.getList("disabled-commands", String.class)) {
            disCommands.add(c.toLowerCase(Locale.ENGLISH));
        }
        if (this.ess instanceof Essence) {
            final Essence plugin = (Essence) this.ess;
            final Set<String> moduleDisabled = plugin.getModules().disabledCommands();
            disCommands.addAll(moduleDisabled);
            final Map<String, Map<String, Object>> declared = plugin.getDescription().getCommands();
            for (final String command : moduleDisabled) {
                final Map<String, Object> definition = declared.get(command);
                if (definition == null) {
                    continue;
                }
                final Object aliases = definition.get("aliases");
                if (!(aliases instanceof Iterable)) {
                    continue;
                }
                for (final Object alias : (Iterable<?>) aliases) {
                    if (alias != null) {
                        final String label = alias.toString().trim().toLowerCase(Locale.ENGLISH);
                        if (!label.isEmpty()) {
                            disCommands.add(label);
                        }
                    }
                }
            }
        }
        for (final String c : config.getKeys()) {
            if (c.startsWith("disable-")) {
                disCommands.add(c.substring(8).toLowerCase(Locale.ENGLISH));
            }
        }
        return disCommands;
    }

    private List<String> _getPlayerCommands() {
        return config.getList("player-commands", String.class);
    }

    @Override
    public boolean isPlayerCommand(final String label) {
        for (final String c : playerCommands) {
            if (!c.equalsIgnoreCase(label)) {
                continue;
            }
            return true;
        }
        return false;
    }

    private List<String> _getOverriddenCommands() {
        return config.getList("overridden-commands", String.class);
    }

    @Override
    public boolean isCommandOverridden(final String name) {
        for (final String c : overriddenCommands) {
            if (!c.equalsIgnoreCase(name)) {
                continue;
            }
            return true;
        }
        return config.getBoolean("override-" + name.toLowerCase(Locale.ENGLISH), false);
    }

    @Override
    public BigDecimal getCommandCost(final IEssenceCommand cmd) {
        return getCommandCost(cmd.getName());
    }

    private Map<String, BigDecimal> _getCommandCosts() {
        final Map<String, CommentedConfigurationNode> section = ConfigurateUtil.getMap(config.getSection("command-costs"));
        if (!section.isEmpty()) {
            final Map<String, BigDecimal> newMap = new HashMap<>();
            for (Map.Entry<String, CommentedConfigurationNode> entry : section.entrySet()) {
                final String command = entry.getKey();
                final CommentedConfigurationNode node = entry.getValue();
                if (command.charAt(0) == '/') {
                    ess.getLogger().warning("Invalid command cost. '" + command + "' should not start with '/'.");
                }
                try {
                    if (ConfigurateUtil.isDouble(node)) {
                        newMap.put(command.toLowerCase(Locale.ENGLISH), BigDecimal.valueOf(node.getDouble()));
                    } else if (ConfigurateUtil.isInt(node)) {
                        newMap.put(command.toLowerCase(Locale.ENGLISH), BigDecimal.valueOf(node.getInt()));
                    } else if (ConfigurateUtil.isString(node)) {
                        final String costString = node.getString();
                        //noinspection ConstantConditions
                        final double cost = Double.parseDouble(costString.trim().replace("$", "").replace(getCurrencySymbol(), "").replaceAll("\\W", ""));
                        newMap.put(command.toLowerCase(Locale.ENGLISH), BigDecimal.valueOf(cost));
                    } else {
                        ess.getLogger().warning("Invalid command cost for: " + command);
                    }
                } catch (final Exception ex) {
                    ess.getLogger().warning("Invalid command cost for: " + command);
                }
            }
            return newMap;
        }
        return null;
    }

    @Override
    public BigDecimal getCommandCost(String name) {
        name = name.replace('.', '_').replace('/', '_');
        if (commandCosts != null && commandCosts.containsKey(name)) {
            return commandCosts.get(name);
        }
        return BigDecimal.ZERO;
    }

    private Set<String> _getSocialSpyCommands() {
        final Set<String> socialspyCommands = new HashSet<>();

        if (config.isList("socialspy-commands")) {
            for (final String c : config.getList("socialspy-commands", String.class)) {
                socialspyCommands.add(c.toLowerCase(Locale.ENGLISH));
            }
        } else {
            socialspyCommands.addAll(Arrays.asList("msg", "r", "mail", "m", "whisper", "emsg", "t", "tell", "er", "reply", "ereply", "email", "action", "describe", "eme", "eaction", "edescribe", "etell", "ewhisper", "pm"));
        }

        return socialspyCommands;
    }

    @Override
    public Set<String> getSocialSpyCommands() {
        return socialSpyCommands;
    }

    @Override
    public boolean getSocialSpyListenMutedPlayers() {
        return config.getBoolean("socialspy-listen-muted-players", true);
    }

    @Override
    public boolean isSocialSpyMessages() {
        return config.getBoolean("socialspy-messages", true);
    }

    @Override
    public boolean isSocialSpyDisplayNames() {
        return config.getBoolean("socialspy-uses-displaynames", true);
    }

    private Set<String> _getMuteCommands() {
        final Set<String> muteCommands = new HashSet<>();
        if (config.isList("mute-commands")) {
            for (final String s : config.getList("mute-commands", String.class)) {
                muteCommands.add(s.toLowerCase(Locale.ENGLISH));
            }
        }

        return muteCommands;
    }

    @Override
    public Set<String> getMuteCommands() {
        return muteCommands;
    }

    private String _getNicknamePrefix() {
        return config.getString("nickname-prefix", "~");
    }

    private boolean _resetNickOnNameChange() {
        return config.getBoolean("reset-nick-on-name-change", false);
    }

    @Override
    public String getNicknamePrefix() {
        return nicknamePrefix;
    }

    @Override
    public boolean isResetNickOnNameChange() {
        return resetNickOnNameChange;
    }

    @Override
    public double getTeleportCooldown() {
        return config.getDouble("teleport-cooldown", 0);
    }

    @Override
    public double getHealCooldown() {
        return config.getDouble("heal-cooldown", 0);
    }

    @Override
    public CommentedConfigurationNode getKitSection() {
        return config.getSection("kits");
    }

    @Override
    public boolean isSkippingUsedOneTimeKitsFromKitList() {
        return config.getBoolean("skip-used-one-time-kits-from-kit-list", false);
    }

    @Override
    public String getOperatorColor() {
        return operatorColor;
    }

    private String _getOperatorColor() {
        final String colorName = config.getString("ops-name-color", null);

        if (colorName == null) {
            return ChatColor.RED.toString();
        } else if (colorName.equalsIgnoreCase("none") || colorName.isEmpty()) {
            return null;
        }

        try {
            return FormatUtil.parseHexColor(colorName);
        } catch (final NumberFormatException ignored) {
        }

        try {
            return ChatColor.valueOf(colorName.toUpperCase(Locale.ENGLISH)).toString();
        } catch (final IllegalArgumentException ignored) {
        }

        final ChatColor lastResort = ChatColor.getByChar(colorName);
        if (lastResort != null) {
            return lastResort.toString();
        }
        // The file documents '0-9 or a-f', 'none' and a hex colour; 'gg' is the first thing past that range, and the
        // fall-through to no colour left every operator name plain with nothing said. The colour stays unset - a config
        // must never stop a boot - but the value is quoted so the operator can correct the line.
        this.ess.getLogger().warning("config.yml's 'ops-name-color' reads '" + colorName + "', which is not a colour "
                + "code (0-9 or a-f), a hex colour, a colour name or 'none'; operators' names will not be coloured "
                + "until it is corrected");
        return null;
    }

    @Override
    public int getSpawnMobLimit() {
        return config.getInt("spawnmob-limit", 10);
    }

    @Override
    public boolean showNonEssCommandsInHelp() {
        return config.getBoolean("non-ess-in-help", true);
    }

    @Override
    public boolean hidePermissionlessHelp() {
        return config.getBoolean("hide-permissionless-help", true);
    }

    @Override
    public int getProtectCreeperMaxHeight() {
        return config.getInt("protect.creeper.max-height", -1);
    }

    @Override
    public boolean areSignsDisabled() {
        return !signsEnabled;
    }

    @Override
    public long getBackupInterval() {
        return config.getInt("backup.interval", 1440); // 1440 = 24 * 60
    }

    @Override
    public String getBackupCommand() {
        return config.getString("backup.command", null);
    }

    @Override
    public boolean isAlwaysRunBackup() {
        return config.getBoolean("backup.always-run", false);
    }

    @Override
    public String getChatFormat(final String group) {
        return getChatFormat(group, null);
    }

    @Override
    public String getChatFormat(final String group, final ChatType chatType) {
        final String mFormat = chatFormats.getFormat(group, chatType, new ChatFormatConfigSupplier(group, chatType));
        if (isDebug()) {
            ess.getLogger().info(String.format("Found format '%s' for group '%s'", mFormat, group));
        }
        return mFormat;
    }

    private class ChatFormatConfigSupplier implements Supplier<String> {
        private final String group;
        private final ChatType chatType;

        ChatFormatConfigSupplier(String group, ChatType chatType) {
            this.group = group;
            this.chatType = chatType;
        }

        @Override
        public String get() {
            final String chatKey = chatType.key();

            final String groupPath = "chat.group-formats." + (group == null ? "Default" : group);
            String configFormat = config.getString(groupPath + "." + chatKey, null);

            if (configFormat == null) {
                configFormat = config.getString(groupPath, null);
            }

            final String formatPath = "chat.format";
            if (configFormat == null) {
                configFormat = config.getString(formatPath + "." + chatKey, null);
            }

            if (configFormat == null) {
                configFormat = config.getString(formatPath, null);
            }

            if (configFormat == null) {
                configFormat = "&7[{GROUP}]&r {DISPLAYNAME}&7:&r {MESSAGE}";
            }

            configFormat = FormatUtil.replaceFormat(configFormat);
            configFormat = configFormat.replace("{DISPLAYNAME}", "%1$s");
            configFormat = configFormat.replace("{MESSAGE}", "%2$s");
            configFormat = configFormat.replace("{GROUP}", "{0}");
            configFormat = configFormat.replace("{WORLD}", "{1}");
            configFormat = configFormat.replace("{WORLDNAME}", "{10}");
            configFormat = configFormat.replace("{SHORTWORLDNAME}", "{2}");
            configFormat = configFormat.replace("{TEAMPREFIX}", "{3}");
            configFormat = configFormat.replace("{TEAMSUFFIX}", "{4}");
            configFormat = configFormat.replace("{TEAMNAME}", "{5}");
            configFormat = configFormat.replace("{PREFIX}", "{6}");
            configFormat = configFormat.replace("{SUFFIX}", "{7}");
            configFormat = configFormat.replace("{USERNAME}", "{8}");
            configFormat = configFormat.replace("{NICKNAME}", "{9}");
            configFormat = "§r".concat(configFormat);
            return configFormat;
        }
    }

    private static class ChatFormats {

        private final Map<String, TypedChatFormat> groupFormats;
        private TypedChatFormat defaultFormat;

        ChatFormats() {
            defaultFormat = null;
            groupFormats = new HashMap<>();
        }

        public String getFormat(String group, ChatType type, Supplier<String> configSupplier) {
            // With such a large synchronize block, we synchronize a potential config deserialization
            // It does not matter as it needs to be done. It's even better as we ensure to do it once
            // TypedChatFormat is also synchronized
            synchronized (this) {
                final TypedChatFormat typedChatFormat;
                if (group == null) {
                    if (defaultFormat == null) {
                        defaultFormat = new TypedChatFormat();
                    }
                    typedChatFormat = defaultFormat;
                } else {
                    typedChatFormat = groupFormats.computeIfAbsent(group, s -> new TypedChatFormat());
                }
                return typedChatFormat.getFormat(type, configSupplier);
            }
        }

        public void clear() {
            synchronized (this) {
                defaultFormat = null;
                groupFormats.clear();
            }
        }

    }

    private static class TypedChatFormat {

        private final Map<ChatType, String> typedFormats;
        private String defaultFormat;

        TypedChatFormat() {
            defaultFormat = null;
            typedFormats = new EnumMap<>(ChatType.class);
        }

        public String getFormat(ChatType type, Supplier<String> configSupplier) {
            final String format;
            if (type == null) {
                if (defaultFormat == null) {
                    defaultFormat = configSupplier.get();
                }
                format = defaultFormat;
            } else {
                format = typedFormats.computeIfAbsent(type, c -> configSupplier.get());
            }
            return format;
        }

    }

    @Override
    public String getWorldAlias(String world) {
        return worldAliases.getOrDefault(world.toLowerCase(), world);
    }

    private Map<String, String> _getWorldAliases() {
        final Map<String, String> map = new HashMap<>();
        final CommentedConfigurationNode section = config.getSection("chat.world-aliases");
        if (section == null) {
            return map;
        }

        for (Map.Entry<String, CommentedConfigurationNode> entry : ConfigurateUtil.getMap(section).entrySet()) {
            map.put(entry.getKey().toLowerCase(), FormatUtil.replaceFormat(entry.getValue().getString()));
        }
        return map;
    }

    @Override
    public boolean getAnnounceNewPlayers() {
        return !config.getString("newbies.announce-format", "-").isEmpty();
    }

    @Override
    public IText getAnnounceNewPlayerFormat() {
        return new SimpleTextInput(FormatUtil.replaceFormat(config.getString("newbies.announce-format", "&dWelcome {DISPLAYNAME} to the server!")));
    }

    @Override
    public String getNewPlayerKit() {
        return config.getString("newbies.kit", "");
    }

    @Override
    public String getNewbieSpawn() {
        return config.getString("newbies.spawnpoint", "default");
    }

    @Override
    public boolean getPerWarpPermission() {
        return config.getBoolean("per-warp-permission", false);
    }

    @Override
    public Map<String, Object> getListGroupConfig() {
        final CommentedConfigurationNode node = config.getSection("list");
        if (node != null && node.isMap()) {
            final Map<String, Object> values = ConfigurateUtil.getRawMap(node);
            if (!values.isEmpty()) {
                return values;
            }
        }
        final Map<String, Object> defaultMap = new HashMap<>();
        if (config.getBoolean("sort-list-by-groups", false)) {
            defaultMap.put("ListByGroup", "ListByGroup");
        } else {
            defaultMap.put("Players", "*");
        }
        return defaultMap;
    }

    /**
     * The configuration this store is serving right now, which is what a config browser shows rather than the bytes on
     * disk: a file edited without a reload is a file the plugin is not serving yet.
     *
     * @return the live configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    @Override
    public void reloadConfig() {
        config.load();
        applyLoadedConfig();
    }

    /**
     * Parses and validates {@code config.yml} into a candidate, leaving the running settings untouched.
     *
     * <p>Only a file that does not parse refuses the whole reload. A file that parses but holds a value no reader here
     * can use costs exactly that value: it is dropped from the candidate with one log line naming the key and what was
     * seen, and every other value in the file is still applied. The rules are the ones the readers below apply — a key
     * read as a list or a section has to hold one, the currency pattern has to be able to carry a number,
     * {@code teleport-when-freed} has to name a policy, and {@code minimum-pay-amount} has to be a number — because
     * those are the values whose readers throw instead of falling back to a default.</p>
     *
     * @return the candidate node, with every unusable value already dropped
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public CommentedConfigurationNode readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode candidate = this.config.readCandidate();
        for (final String key : LIST_KEYS) {
            final CommentedConfigurationNode node = candidate.node(key.split("\\."));
            if (!node.virtual() && node.raw() != null && !node.isList()) {
                this.drop(candidate, key, "a list", node);
            }
        }
        for (final String key : MAP_KEYS) {
            final CommentedConfigurationNode node = candidate.node(key.split("\\."));
            if (!node.virtual() && node.raw() != null && !node.isMap()) {
                this.drop(candidate, key, "a section of keys", node);
            }
        }
        final CommentedConfigurationNode format = candidate.node("currency-format");
        if (isSet(format) && !isUsablePattern(format.raw() instanceof String ? (String) format.raw() : null)) {
            this.drop(candidate, "currency-format", "a decimal pattern such as #,##0.00", format);
        }
        final CommentedConfigurationNode freed = candidate.node("teleport-when-freed");
        if (isSet(freed)) {
            if (!(freed.raw() instanceof String)) {
                this.drop(candidate, "teleport-when-freed", "back, off or a policy name", freed);
            } else {
                final String policy = ((String) freed.raw()).replace("false", "off").toUpperCase(Locale.ROOT);
                try {
                    TeleportWhenFreePolicy.valueOf(policy);
                } catch (final IllegalArgumentException refused) {
                    this.drop(candidate, "teleport-when-freed", "back, off or a policy name", freed);
                }
            }
        }
        final CommentedConfigurationNode minimumPay = candidate.node("minimum-pay-amount");
        if (isSet(minimumPay)) {
            try {
                new BigDecimal(String.valueOf(minimumPay.raw()).trim());
            } catch (final NumberFormatException refused) {
                this.drop(candidate, "minimum-pay-amount", "a number", minimumPay);
            }
        }
        return candidate;
    }

    /**
     * The checks {@link #readCandidate()} applies, run over a tree without changing it: what a reload of that tree
     * would drop, reported rather than applied.
     *
     * <p>The two callers answer differently on purpose. A reload is where an unusable value is repaired by falling
     * back to its default, so one bad key costs one setting and the rest of the file still loads. An editor is writing
     * what a person just typed, so the same rule refuses the draft before it reaches the disk: writing first and
     * reporting afterwards would already have changed the file the operator did not want changed.</p>
     *
     * @param candidate the tree a write would produce
     * @return one problem per value this class could not read, empty when it would accept the whole tree
     */
    public List<ConfigProblem> problemsIn(final CommentedConfigurationNode candidate) {
        final List<ConfigProblem> problems = new ArrayList<>();
        for (final String key : LIST_KEYS) {
            final CommentedConfigurationNode node = candidate.node(key.split("\\."));
            if (!node.virtual() && node.raw() != null && !node.isList()) {
                problems.add(ConfigProblem.of(this.config.getFile(), key, "a list", ConfigNodes.describe(node)));
            }
        }
        for (final String key : MAP_KEYS) {
            final CommentedConfigurationNode node = candidate.node(key.split("\\."));
            if (!node.virtual() && node.raw() != null && !node.isMap()) {
                problems.add(ConfigProblem.of(this.config.getFile(), key, "a section of keys",
                        ConfigNodes.describe(node)));
            }
        }
        final CommentedConfigurationNode format = candidate.node("currency-format");
        if (isSet(format) && !isUsablePattern(format.raw() instanceof String ? (String) format.raw() : null)) {
            problems.add(ConfigProblem.of(this.config.getFile(), "currency-format",
                    "a decimal pattern such as #,##0.00", ConfigNodes.describe(format)));
        }
        final CommentedConfigurationNode freed = candidate.node("teleport-when-freed");
        if (isSet(freed) && !isPolicy(freed.raw())) {
            problems.add(ConfigProblem.of(this.config.getFile(), "teleport-when-freed", "back, off or a policy name",
                    ConfigNodes.describe(freed)));
        }
        final CommentedConfigurationNode minimumPay = candidate.node("minimum-pay-amount");
        if (isSet(minimumPay) && !isNumber(minimumPay.raw())) {
            problems.add(ConfigProblem.of(this.config.getFile(), "minimum-pay-amount", "a number",
                    ConfigNodes.describe(minimumPay)));
        }
        problems.addAll(dev.essence.core.config.ModuleSettingChecks.problemsIn(candidate,
                this.config.getRootNode(), this.config.getFile()));
        return problems;
    }

    /** Whether a raw value names a {@link TeleportWhenFreePolicy}, which is what its reader calls {@code valueOf} on. */
    private static boolean isPolicy(final Object raw) {
        if (!(raw instanceof String)) {
            return false;
        }
        try {
            TeleportWhenFreePolicy.valueOf(((String) raw).replace("false", "off").toUpperCase(Locale.ROOT));
            return true;
        } catch (final IllegalArgumentException refused) {
            return false;
        }
    }

    /** Whether a raw value is a number, which is what its reader parses instead of defaulting. */
    private static boolean isNumber(final Object raw) {
        try {
            new BigDecimal(String.valueOf(raw).trim());
            return true;
        } catch (final NumberFormatException refused) {
            return false;
        }
    }

    /**
     * Whether a pattern can carry a currency number at all.
     *
     * <p>{@link DecimalFormat} accepts more than it can express: a pattern with no digit placeholder, such as
     * {@code "["}, is not refused, it just formats every amount as the literal. A pattern the plugin cannot render a
     * number with is no more usable than one it refuses outright, so both are treated the same way.</p>
     */
    private static boolean isUsablePattern(final String pattern) {
        if (pattern == null || pattern.trim().isEmpty()) {
            return false;
        }
        boolean placeholder = false;
        for (int i = 0; i < pattern.length() && !placeholder; i++) {
            final char c = pattern.charAt(i);
            placeholder = c == '0' || c == '#' || c == '@';
        }
        if (!placeholder) {
            return false;
        }
        try {
            new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.US));
            return true;
        } catch (final IllegalArgumentException refused) {
            return false;
        }
    }

    /** Whether a key is present with a value at all, which a reload leaves alone when it is not. */
    private static boolean isSet(final CommentedConfigurationNode node) {
        return !node.virtual() && node.raw() != null;
    }

    /**
     * Drops one unusable value from a candidate and says so once.
     *
     * <p>The file itself is left alone: the operator's edit stays where they made it, and only the running settings
     * fall back to the default for that key. A reload of the same file says the same thing again, which is what makes
     * the line findable rather than a one-off in a log nobody kept.</p>
     */
    private void drop(final CommentedConfigurationNode candidate, final String key, final String expected,
                      final CommentedConfigurationNode node) {
        Essence.getWrappedLogger().warning(this.config.getFile().getName() + ": '" + key + "' should be " + expected
                + " but is " + ConfigNodes.describe(node) + " ('" + node.raw()
                + "'); that value is ignored and its default applies");
        try {
            candidate.node(key.split("\\.")).set(null);
        } catch (final SerializationException impossible) {
            throw new IllegalStateException("could not drop the unusable value at " + key, impossible);
        }
    }

    /**
     * Makes a candidate this class already validated the settings the plugin runs on, by merging it into the live node.
     *
     * <p>The running {@link EssenceConfiguration} and its node are the same objects before and after, so every holder
     * of {@link ISettings} — and any reference to this instance — observes the new values; nothing is replaced.</p>
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final CommentedConfigurationNode candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate);
        this.config.merge(candidate);
        this.applyLoadedConfig();
        // The message bundle is the one part of config.yml whose application is a load rather than an assignment:
        // 'locale' has to be re-resolved or every player keeps the text of the language that was live before the
        // merge. It runs last, so a failure there cannot leave a setting unapplied.
        if (this.ess instanceof Essence) {
            ((Essence) this.ess).getI18n().updateLocale(getLocale());
        }
        return counts;
    }

    /**
     * Derives every setting from the node this configuration holds. Split from {@link #reloadConfig()} so a reload can
     * swap a node it parsed and validated without reading the file a second time.
     */
    private void applyLoadedConfig() {
        // The module toggles are read before the disabled-command set is built, because a command whose module is off
        // is reported as disabled by the same lookup the help list and tab completion already read.
        if (this.ess instanceof Essence) {
            ((Essence) this.ess).getModules().load(config.getRootNode());
        }
        watchedConfigFiles = config.getList("watched-config-files", String.class);
        noGodWorlds = new HashSet<>(config.getList("no-god-in-worlds", String.class));
        enabledSigns = _getEnabledSigns();
        teleportSafety = _isTeleportSafetyEnabled();
        forceDisableTeleportSafety = _isForceDisableTeleportSafety();
        teleportInvulnerabilityTime = _getTeleportInvulnerability();
        teleportInvulnerability = _isTeleportInvulnerability();
        disableItemPickupWhileAfk = _getDisableItemPickupWhileAfk();
        registerBackInListener = _registerBackInListener();
        cancelAfkOnInteract = _cancelAfkOnInteract();
        cancelAfkOnMove = _cancelAfkOnMove();
        getFreezeAfkPlayers = _getFreezeAfkPlayers();
        sleepIgnoresAfkPlayers = _sleepIgnoresAfkPlayers();
        afkListName = _getAfkListName();
        isAfkListName = afkListName != null && !afkListName.equalsIgnoreCase("none");
        broadcastAfkMessage = _broadcastAfkMessage();
        itemSpawnBl = _getItemSpawnBlacklist();
        loginAttackDelay = _getLoginAttackDelay();
        signUsePerSecond = _getSignUsePerSecond();
        chatFormats.clear();
        changeDisplayName = _changeDisplayName();
        disabledCommands = _getDisabledCommands();
        overriddenCommands = _getOverriddenCommands();
        playerCommands = _getPlayerCommands();

        final KnownCommandsProvider knownCommandsProvider = ess.provider(KnownCommandsProvider.class);

        // This will be late loaded
        if (knownCommandsProvider != null) {
            boolean mapModified = false;
            if (!disabledBukkitCommands.isEmpty()) {
                if (isDebug()) {
                    ess.getLogger().log(Level.INFO, "Re-adding " + disabledBukkitCommands.size() + " disabled commands!");
                }
                knownCommandsProvider.getKnownCommands().putAll(disabledBukkitCommands);
                disabledBukkitCommands.clear();
                mapModified = true;
            }

            if (reloadCount.get() < 2) {
                // on startup: add plugins again in case they registered commands with the new API
                // we need to schedule this task before any of the below tasks using _addAlternativeCommand.
                ess.scheduleSyncDelayedTask(() -> {
                    for (final Plugin plugin : ess.getServer().getPluginManager().getPlugins()) {
                        if (plugin.isEnabled()) {
                            ess.getAlternativeCommandsHandler().addPlugin(plugin);
                        }
                    }
                });
            }

            for (final String command : disabledCommands) {
                final String effectiveAlias = command.toLowerCase(Locale.ENGLISH);
                final Command toDisable = ess.getPluginCommand(effectiveAlias);
                if (toDisable != null) {
                    if (isDebug()) {
                        ess.getLogger().log(Level.INFO, "Attempting removal of " + effectiveAlias);
                    }
                    final Command removed = knownCommandsProvider.getKnownCommands().remove(effectiveAlias);
                    if (removed != null) {
                        if (isDebug()) {
                            ess.getLogger().log(Level.INFO, "Adding command " + effectiveAlias + " to disabled map!");
                        }
                        disabledBukkitCommands.put(effectiveAlias, removed);
                    }

                    // This is 2 because Settings are reloaded twice in the startup lifecycle
                    if (reloadCount.get() < 2) {
                        ess.scheduleSyncDelayedTask(() -> _addAlternativeCommand(effectiveAlias, toDisable));
                    } else {
                        _addAlternativeCommand(effectiveAlias, toDisable);
                    }
                    mapModified = true;
                }
            }

            final SyncCommandsProvider syncCommandsProvider = ess.provider(SyncCommandsProvider.class);

            if (mapModified) {
                if (isDebug()) {
                    ess.getLogger().log(Level.INFO, "Syncing commands");
                }
                if (reloadCount.get() < 2) {
                    ess.scheduleSyncDelayedTask(syncCommandsProvider::syncCommands);
                } else {
                    syncCommandsProvider.syncCommands();
                }
            }
        }

        nicknamePrefix = _getNicknamePrefix();
        resetNickOnNameChange = _resetNickOnNameChange();
        operatorColor = _getOperatorColor();
        changePlayerListName = _changePlayerListName();
        configDebug = _isDebug();
        prefixsuffixconfigured = _isPrefixSuffixConfigured();
        addprefixsuffix = _addPrefixSuffix();
        disablePrefix = _disablePrefix();
        disableSuffix = _disableSuffix();
        chatRadius = _getChatRadius();
        chatShout = _getChatShout();
        chatQuestion = _getChatQuestion();
        commandCosts = _getCommandCosts();
        socialSpyCommands = _getSocialSpyCommands();
        warnOnBuildDisallow = _warnOnBuildDisallow();
        mailsPerMinute = _getMailsPerMinute();
        maxMoney = _getMaxMoney();
        minMoney = _getMinMoney();
        permissionsLagWarning = _getPermissionsLagWarning();
        economyLagWarning = _getEconomyLagWarning();
        economyLog = _isEcoLogEnabled();
        economyLogUUID = _isEcoLogUUIDEnabled();
        economyLogUpdate = _isEcoLogUpdateEnabled();
        economyDisabled = _isEcoDisabled();
        allowSilentJoin = _allowSilentJoinQuit();
        customJoinMessage = _getCustomJoinMessage();
        isCustomJoinMessage = !customJoinMessage.equals("none");
        customQuitMessage = _getCustomQuitMessage();
        isCustomQuitMessage = !customQuitMessage.equals("none");
        customNewUsernameMessage = _getCustomNewUsernameMessage();
        isCustomNewUsernameMessage = !customNewUsernameMessage.equals("none");
        muteCommands = _getMuteCommands();
        spawnOnJoinGroups = _getSpawnOnJoinGroups();
        commandCooldowns = _getCommandCooldowns();
        npcsInBalanceRanking = _isNpcsInBalanceRanking();
        currencyFormat = _getCurrencyFormat();
        unprotectedSigns = _getUnprotectedSign();
        defaultEnabledConfirmCommands = _getDefaultEnabledConfirmCommands();
        teleportWhenFreePolicy = _getTeleportWhenFreePolicy();
        isCompassTowardsHomePerm = _isCompassTowardsHomePerm();
        isAllowWorldInBroadcastworld = _isAllowWorldInBroadcastworld();
        itemDbType = _getItemDbType();
        allowOldIdSigns = _allowOldIdSigns();
        isWaterSafe = _isWaterSafe();
        isSafeUsermap = _isSafeUsermap();
        logCommandBlockCommands = _logCommandBlockCommands();
        logConsoleCommands = _logConsoleCommands();
        nickBlacklist = _getNickBlacklist();
        maxProjectileSpeed = _getMaxProjectileSpeed();
        removeEffectsOnHeal = _isRemovingEffectsOnHeal();
        vanishingItemPolicy = _getVanishingItemsPolicy();
        bindingItemPolicy = _getBindingItemsPolicy();
        currencySymbol = _getCurrencySymbol();
        worldAliases = _getWorldAliases();
        primaryColor = _getPrimaryColor();
        secondaryColor = _getSecondaryColor();
        multiplierPerms = _getMultiplierPerms();
        defaultMultiplier = _getDefaultMultiplier();
        afkTimeoutCommands = _getAfkTimeoutCommands();

        reloadCount.incrementAndGet();
    }

    void _lateLoadItemSpawnBlacklist() {
        itemSpawnBl = _getItemSpawnBlacklist();
    }

    @Override
    public List<Material> itemSpawnBlacklist() {
        return itemSpawnBl;
    }

    private List<Material> _getItemSpawnBlacklist() {
        final List<Material> epItemSpwn = new ArrayList<>();
        //noinspection deprecation
        final IItemDb itemDb = ess.getItemDb();
        if (itemDb == null || !itemDb.isReady()) {
            ess.getLogger().log(Level.FINE, "Skipping item spawn blacklist read; item DB not yet loaded.");
            return epItemSpwn;
        }
        for (String itemName : config.getString("item-spawn-blacklist", "").split(",")) {
            itemName = itemName.trim();
            if (itemName.isEmpty()) {
                continue;
            }
            try {
                final ItemStack iStack = itemDb.get(itemName);
                epItemSpwn.add(iStack.getType());
            } catch (final Exception ex) {
                ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("unknownItemInList", itemName, "item-spawn-blacklist")), ex);
            }
        }
        return epItemSpwn;
    }

    @Override
    public List<EssenceSign> enabledSigns() {
        return enabledSigns;
    }

    private List<EssenceSign> _getEnabledSigns() {
        this.signsEnabled = false; // Ensure boolean resets on reload.

        final List<EssenceSign> newSigns = new ArrayList<>();

        for (String signName : config.getList("enabledSigns", String.class)) {
            signName = signName.trim().toUpperCase(Locale.ENGLISH);
            if (signName.isEmpty()) {
                continue;
            }
            if (signName.equals("COLOR") || signName.equals("COLOUR")) {
                signsEnabled = true;
                continue;
            }
            try {
                newSigns.add(Signs.valueOf(signName).getSign());
            } catch (final Exception ex) {
                ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("unknownItemInList", signName, "enabledSigns")));
                continue;
            }
            signsEnabled = true;
        }
        return newSigns;
    }

    private boolean _warnOnBuildDisallow() {
        return config.getBoolean("protect.disable.warn-on-build-disallow", false);
    }

    @Override
    public boolean warnOnBuildDisallow() {
        return warnOnBuildDisallow;
    }

    private boolean _isDebug() {
        return config.getBoolean("debug", false);
    }

    @Override
    public boolean isDebug() {
        return debug || configDebug;
    }

    @Override
    public void setDebug(final boolean debug) {
        this.debug = debug;
    }

    @Override
    public boolean warnOnSmite() {
        return config.getBoolean("warn-on-smite", true);
    }

    @Override
    public boolean permissionBasedItemSpawn() {
        return config.getBoolean("permission-based-item-spawn", false);
    }

    @Override
    public String getLocale() {
        return config.getString("locale", "");
    }

    @Override
    public boolean isPerPlayerLocale() {
        return config.getBoolean("per-player-locale", false);
    }

    private String currencySymbol = "$";

    // A valid currency symbol value must be one non-integer character.
    private String _getCurrencySymbol() {
        final String value = config.getString("currency-symbol", "$").trim();
        if (value.length() > 1 || value.matches("\\d")) {
            // '$' is still substituted - a currency symbol must never stop a server booting - but a symbol is one
            // non-digit character, and 'USD' is the mistake everyone makes: replacing it in silence left a server
            // formatting money with a symbol its own config.yml does not show.
            this.ess.getLogger().warning("config.yml's 'currency-symbol' reads '" + value
                    + "', which is not a currency symbol; using '$' until it is corrected - the key takes one "
                    + "character, and not a digit");
            return "$";
        }
        return value;
    }

    @Override
    public String getCurrencySymbol() {
        return currencySymbol;
    }

    @Override
    public boolean isCurrencySymbolSuffixed() {
        return config.getBoolean("currency-symbol-suffix", false);
    }

    // #easteregg
    @Override
    @Deprecated
    public boolean isTradeInStacks(final int id) {
        return config.getBoolean("trade-in-stacks-" + id, false);
    }

    // #easteregg
    @Override
    public boolean isTradeInStacks(final Material type) {
        return config.getBoolean("trade-in-stacks." + type.toString().toLowerCase().replace("_", ""), false);
    }

    public boolean _isEcoDisabled() {
        return config.getBoolean("disable-eco", false);
    }

    @Override
    public boolean isEcoDisabled() {
        return economyDisabled;
    }

    @Override
    public boolean getProtectPreventSpawn(final String creatureName) {
        return config.getBoolean("protect.prevent.spawn." + creatureName, false);
    }

    @Override
    public List<String> getProtectListRaw(String configName) {
        final List<String> list = new ArrayList<>();
        for (String itemName : config.getString(configName, "").split(",")) {
            itemName = itemName.trim();
            if (itemName.isEmpty()) {
                continue;
            }

            list.add(itemName);
        }
        return list;
    }

    @Override
    public List<Material> getProtectList(final String configName) {
        final List<Material> list = new ArrayList<>();
        for (String itemName : getProtectListRaw(configName)) {
            Material mat = EnumUtil.getMaterial(itemName.toUpperCase());

            if (mat == null) {
                try {
                    final ItemStack itemStack = ess.getItemDb().get(itemName);
                    mat = itemStack.getType();
                } catch (final Exception ignored) {
                }
            }

            if (mat == null) {
                ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("unknownItemInList", itemName, configName)));
            } else {
                list.add(mat);
            }
        }
        return list;
    }

    @Override
    public String getProtectString(final String configName) {
        return config.getString(configName, null);
    }

    @Override
    public boolean getProtectBoolean(final String configName, final boolean def) {
        return config.getBoolean(configName, def);
    }

    private BigDecimal _getMaxMoney() {
        return config.getBigDecimal("max-money", DEFAULT_MAX_MONEY);
    }

    @Override
    public BigDecimal getMaxMoney() {
        return maxMoney;
    }

    private BigDecimal _getMinMoney() {
        BigDecimal min = config.getBigDecimal("min-money", DEFAULT_MIN_MONEY);
        if (min.signum() > 0) {
            min = min.negate();
        }
        return min;
    }

    @Override
    public BigDecimal getMinMoney() {
        return minMoney;
    }

    @Override
    public boolean isEcoLogEnabled() {
        return economyLog;
    }

    public boolean _isEcoLogEnabled() {
        return config.getBoolean("economy-log-enabled", false);
    }

    public boolean _isEcoLogUUIDEnabled() {
        return config.getBoolean("economy-log-uuids", false);
    }

    public boolean isEcoLogUUIDEnabled() {
        return economyLogUUID;
    }

    @Override
    public boolean isEcoLogUpdateEnabled() {
        return economyLogUpdate;
    }

    @Override
    public boolean realNamesOnList() {
        return config.getBoolean("real-names-on-list", false);
    }

    public boolean _isEcoLogUpdateEnabled() {
        return config.getBoolean("economy-log-update-enabled", false);
    }

    @Override
    public boolean removeGodOnDisconnect() {
        return config.getBoolean("remove-god-on-disconnect", false);
    }

    private boolean _changeDisplayName() {
        return config.getBoolean("change-displayname", true);
    }

    @Override
    public boolean changeDisplayName() {
        return changeDisplayName;
    }

    private boolean _changePlayerListName() {
        return config.getBoolean("change-playerlist", false);
    }

    @Override
    public boolean changePlayerListName() {
        return changePlayerListName;
    }

    @Override
    public boolean changeTabCompleteName() {
        return config.getBoolean("change-tab-complete-name", false);
    }

    @Override
    public boolean useBukkitPermissions() {
        return config.getBoolean("use-bukkit-permissions", false);
    }

    private boolean _addPrefixSuffix() {
        return config.getBoolean("add-prefix-suffix", false);
    }

    private boolean _isPrefixSuffixConfigured() {
        return config.hasProperty("add-prefix-suffix");
    }

    @Override
    public void setEssenceChatActive(final boolean essenceChatActive) {
        this.essenceChatActive = essenceChatActive;
    }

    @Override
    public boolean addPrefixSuffix() {
        return prefixsuffixconfigured ? addprefixsuffix : essenceChatActive;
    }

    private boolean _disablePrefix() {
        return config.getBoolean("disablePrefix", false);
    }

    @Override
    public boolean disablePrefix() {
        return disablePrefix;
    }

    private boolean _disableSuffix() {
        return config.getBoolean("disableSuffix", false);
    }

    @Override
    public boolean disableSuffix() {
        return disableSuffix;
    }

    @Override
    public long getAutoAfk() {
        return config.getLong("auto-afk", 300);
    }

    @Override
    public long getAutoAfkTimeout() {
        return config.getLong("auto-afk-timeout", config.getLong("auto-afk-kick", -1));
    }

    private List<String> _getAfkTimeoutCommands() {
        return new ArrayList<>(config.getList("afk-timeout-commands", String.class));
    }

    @Override
    public List<String> getAfkTimeoutCommands() {
        return afkTimeoutCommands;
    }

    @Override
    public boolean getFreezeAfkPlayers() {
        return getFreezeAfkPlayers;
    }

    private boolean _getFreezeAfkPlayers() {
        return config.getBoolean("freeze-afk-players", false);
    }

    @Override
    public boolean cancelAfkOnMove() {
        return cancelAfkOnMove;
    }

    private boolean _cancelAfkOnMove() {
        return config.getBoolean("cancel-afk-on-move", true);
    }

    @Override
    public boolean cancelAfkOnInteract() {
        return cancelAfkOnInteract;
    }

    private boolean _cancelAfkOnInteract() {
        return config.getBoolean("cancel-afk-on-interact", true);
    }

    @Override
    public boolean cancelAfkOnChat() {
        return config.getBoolean("cancel-afk-on-chat", true);
    }

    @Override
    public boolean cancelAfkOnFish() {
        return config.getBoolean("cancel-afk-on-fish", true);
    }

    @Override
    public boolean sleepIgnoresAfkPlayers() {
        return sleepIgnoresAfkPlayers;
    }

    private boolean _sleepIgnoresAfkPlayers() {
        return config.getBoolean("sleep-ignores-afk-players", true);
    }

    @Override
    public boolean sleepIgnoresVanishedPlayers() {
        return config.getBoolean("sleep-ignores-vanished-player", true);
    }

    public String _getAfkListName() {
        return FormatUtil.replaceFormat(config.getString("afk-list-name", "none"));
    }

    @Override
    public boolean isAfkListName() {
        return isAfkListName;
    }

    @Override
    public String getAfkListName() {
        return afkListName;
    }

    @Override
    public boolean broadcastAfkMessage() {
        return broadcastAfkMessage;
    }

    private boolean _broadcastAfkMessage() {
        return config.getBoolean("broadcast-afk-message", true);
    }

    @Override
    public boolean areDeathMessagesEnabled() {
        return config.getBoolean("death-messages", true);
    }

    public KeepInvPolicy _getVanishingItemsPolicy() {
        return parseKeepInvPolicy("vanishing-items-policy");
    }

    /**
     * Reads one keep-inventory policy key, and says so when the word in it is not one the policy names.
     *
     * <p>Both keys document {@code keep}, {@code drop} and {@code delete}, and the parse used to catch the unmapped word
     * and return {@code KEEP} in silence: an operator who typed {@code dlete} meaning {@code delete} kept cursed and
     * bound items, and read a config.yml that looked applied. The fallback is still {@code KEEP} - a config must never
     * stop a server booting - but the operator now hears which word was ignored.</p>
     *
     * @param configKey the key to read, quoted in the warning so the operator knows which line to correct
     * @return the policy the word names, or {@code KEEP} when it names none
     */
    private KeepInvPolicy parseKeepInvPolicy(final String configKey) {
        final String value = config.getString(configKey, "keep").toLowerCase(Locale.ENGLISH);
        try {
            return KeepInvPolicy.valueOf(value.toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException notOneOfTheThree) {
            this.ess.getLogger().warning("config.yml's '" + configKey + "' reads '" + value + "', which is not one of "
                    + "keep, drop or delete; keeping the item until it is corrected");
            return KeepInvPolicy.KEEP;
        }
    }

    @Override
    public KeepInvPolicy getVanishingItemsPolicy() {
        return vanishingItemPolicy;
    }

    public KeepInvPolicy _getBindingItemsPolicy() {
        return parseKeepInvPolicy("binding-items-policy");
    }

    @Override
    public KeepInvPolicy getBindingItemsPolicy() {
        return bindingItemPolicy;
    }

    @Override
    public Set<String> getNoGodWorlds() {
        return noGodWorlds;
    }

    @Override
    public boolean getRepairEnchanted() {
        return config.getBoolean("repair-enchanted", true);
    }

    @Override
    public boolean allowUnsafeEnchantments() {
        return config.getBoolean("unsafe-enchantments", false);
    }

    @Override
    public boolean isWorldTeleportPermissions() {
        return config.getBoolean("world-teleport-permissions", false);
    }

    @Override
    public boolean isWorldHomePermissions() {
        return config.getBoolean("world-home-permissions", false);
    }

    @Override
    public boolean registerBackInListener() {
        return registerBackInListener;
    }

    @Override
    public int getMaxTreeCommandRange() {
        return config.getInt("tree-command-range-limit", 300);
    }

    private boolean _registerBackInListener() {
        return config.getBoolean("register-back-in-listener", false);
    }

    @Override
    public boolean getDisableItemPickupWhileAfk() {
        return disableItemPickupWhileAfk;
    }

    private boolean _getDisableItemPickupWhileAfk() {
        return config.getBoolean("disable-item-pickup-while-afk", false);
    }

    /**
     * Reads one listener-priority key, and says so when the word in it is not one this method knows.
     *
     * <p>The two keys document a closed set, and this method used to end in a bare {@code EventPriority.NORMAL}: a typo
     * read as a server that had accepted the edit. {@code respawn-listener-priority} ships {@code high}, so {@code
     * hihg} in that line inverted the operator's ordering against every other respawn listener with nothing in the log
     * to say the word had been ignored. The default is still what an unreadable word gets - a config must never stop a
     * server booting - but the operator now hears about it.</p>
     *
     * @param configKey the key to read, quoted in the warning so the operator knows which line to correct
     * @return the priority the word names, or {@code NORMAL} when it names none
     */
    private EventPriority getPriority(final String configKey) {
        final String priority = config.getString(configKey, "normal").toLowerCase(Locale.ENGLISH);
        if ("none".equals(priority)) {
            return null;
        }
        if ("lowest".equals(priority)) {
            return EventPriority.LOWEST;
        }
        if ("low".equals(priority)) {
            return EventPriority.LOW;
        }
        if ("normal".equals(priority)) {
            return EventPriority.NORMAL;
        }
        if ("high".equals(priority)) {
            return EventPriority.HIGH;
        }
        if ("highest".equals(priority)) {
            return EventPriority.HIGHEST;
        }
        this.ess.getLogger().warning("config.yml's '" + configKey + "' reads '" + priority + "', which is not one of "
                + "none, lowest, low, normal, high or highest; using 'normal' until it is corrected");
        return EventPriority.NORMAL;
    }

    @Override
    public EventPriority getRespawnPriority() {
        return getPriority("respawn-listener-priority");
    }

    @Override
    public EventPriority getSpawnJoinPriority() {
        return getPriority("spawn-join-listener-priority");
    }

    @Override
    public long getTpaAcceptCancellation() {
        return config.getLong("tpa-accept-cancellation", 120);
    }

    @Override
    public int getTpaMaxRequests() {
        return config.getInt("tpa-max-requests", 5);
    }

    private long _getTeleportInvulnerability() {
        return config.getLong("teleport-invulnerability", 0) * 1000;
    }

    @Override
    public long getTeleportInvulnerability() {
        return teleportInvulnerabilityTime;
    }

    private boolean _isTeleportInvulnerability() {
        return config.getLong("teleport-invulnerability", 0) > 0;
    }

    @Override
    public boolean isTeleportInvulnerability() {
        return teleportInvulnerability;
    }

    private long _getLoginAttackDelay() {
        return config.getLong("login-attack-delay", 0) * 1000;
    }

    @Override
    public long getLoginAttackDelay() {
        return loginAttackDelay;
    }

    private int _getSignUsePerSecond() {
        final int perSec = config.getInt("sign-use-per-second", 4);
        return perSec > 0 ? perSec : 1;
    }

    @Override
    public int getSignUsePerSecond() {
        return signUsePerSecond;
    }

    @Override
    public double getMaxFlySpeed() {
        final double maxSpeed = config.getDouble("max-fly-speed", 0.8);
        return maxSpeed > 1.0 ? 1.0 : Math.abs(maxSpeed);
    }

    @Override
    public double getMaxWalkSpeed() {
        final double maxSpeed = config.getDouble("max-walk-speed", 0.8);
        return maxSpeed > 1.0 ? 1.0 : Math.abs(maxSpeed);
    }

    private int _getMailsPerMinute() {
        return config.getInt("mails-per-minute", 1000);
    }

    @Override
    public int getMailsPerMinute() {
        return mailsPerMinute;
    }

    @Override
    public boolean isMailAttachmentsEnabled() {
        return config.getBoolean("mail.attachments.enabled", true);
    }

    @Override
    public boolean isMailItemAttachmentEnabled() {
        return config.getBoolean("mail.attachments.item-enabled", true);
    }

    @Override
    public boolean isMailMoneyAttachmentEnabled() {
        return config.getBoolean("mail.attachments.money-enabled", true);
    }

    @Override
    public BigDecimal getMaxMailMoneyAttachment() {
        return new BigDecimal(config.getString("mail.attachments.max-money", "10000"));
    }

    private long _getEconomyLagWarning() {
        // Default to 25ms
        return (long) (config.getDouble("economy-lag-warning", 25.0) * 1000000);
    }

    @Override
    public long getEconomyLagWarning() {
        return economyLagWarning;
    }

    private long _getPermissionsLagWarning() {
        // Default to 25ms
        return (long) (config.getDouble("permissions-lag-warning", 25.0) * 1000000);
    }

    @Override
    public long getPermissionsLagWarning() {
        return permissionsLagWarning;
    }

    @Override
    public long getMaxMute() {
        return config.getLong("max-mute-time", -1);
    }

    @Override
    public long getMaxTempban() {
        return config.getLong("max-tempban-time", -1);
    }

    @Override
    public int getMaxNickLength() {
        return config.getInt("max-nick-length", 30);
    }

    @Override
    public boolean ignoreColorsInMaxLength() {
        return config.getBoolean("ignore-colors-in-max-nick-length", false);
    }

    @Override
    public boolean hideDisplayNameInVanish() {
        return config.getBoolean("hide-displayname-in-vanish", false);
    }

    public boolean _allowSilentJoinQuit() {
        return config.getBoolean("allow-silent-join-quit", false);
    }

    @Override
    public boolean allowSilentJoinQuit() {
        return allowSilentJoin;
    }

    public String _getCustomJoinMessage() {
        return FormatUtil.replaceFormat(config.getString("custom-join-message", "none"));
    }

    @Override
    public String getCustomJoinMessage() {
        return customJoinMessage;
    }

    @Override
    public boolean isCustomJoinMessage() {
        return isCustomJoinMessage;
    }

    public String _getCustomQuitMessage() {
        return FormatUtil.replaceFormat(config.getString("custom-quit-message", "none"));
    }

    @Override
    public String getCustomQuitMessage() {
        return customQuitMessage;
    }

    @Override
    public boolean isCustomQuitMessage() {
        return isCustomQuitMessage;
    }

    public String _getCustomNewUsernameMessage() {
        return FormatUtil.replaceFormat(config.getString("custom-new-username-message", "none"));
    }

    @Override
    public String getCustomNewUsernameMessage() {
        return customNewUsernameMessage;
    }

    @Override
    public boolean isCustomNewUsernameMessage() {
        return isCustomNewUsernameMessage;
    }

    @Override
    public boolean isCustomServerFullMessage() {
        return config.getBoolean("use-custom-server-full-message", true);
    }

    @Override
    public boolean isCustomWhitelistMessage() {
        return config.getBoolean("use-custom-whitelist-message", true);
    }

    @Override
    public int getJoinQuitMessagePlayerCount() {
        return config.getInt("hide-join-quit-messages-above", -1);
    }

    @Override
    public boolean hasJoinQuitMessagePlayerCount() {
        return getJoinQuitMessagePlayerCount() >= 0;
    }

    @Override
    public boolean isNotifyNoNewMail() {
        return config.getBoolean("notify-no-new-mail", true);
    }

    @Override
    public boolean isDropItemsIfFull() {
        return config.getBoolean("drop-items-if-full", false);
    }

    // #easteregg
    @Override
    public int getMaxUserCacheCount() {
        final long count = Runtime.getRuntime().maxMemory() / 1024 / 1024;
        return config.getInt("max-user-cache-count", (int) count);
    }

    // #easteregg
    @Override
    public long getMaxUserCacheValueExpiry() {
        return config.getLong("max-user-cache-value-expiry", 600);
    }

    @Override
    public boolean isLastMessageReplyRecipient() {
        return config.getBoolean("last-message-reply-recipient", false);
    }

    @Override
    public boolean isReplyToVanished() {
        return config.getBoolean("last-message-reply-vanished", true);
    }

    @Override
    public BigDecimal getMinimumPayAmount() {
        return new BigDecimal(config.getString("minimum-pay-amount", "0.001"));
    }

    @Override
    public boolean isPayExcludesIgnoreList() {
        return config.getBoolean("pay-excludes-ignore-list", false);
    }

    @Override
    public long getLastMessageReplyRecipientTimeout() {
        return config.getLong("last-message-reply-recipient-timeout", 180);
    }

    @Override
    public boolean isMilkBucketEasterEggEnabled() {
        return config.getBoolean("milk-bucket-easter-egg", true);
    }

    @Override
    public boolean isSendFlyEnableOnJoin() {
        return config.getBoolean("send-fly-enable-on-join", true);
    }

    @Override
    public boolean isWorldTimePermissions() {
        return config.getBoolean("world-time-permissions", false);
    }

    @Override
    public boolean isSpawnOnJoin() {
        return !this.spawnOnJoinGroups.isEmpty();
    }

    public List<String> _getSpawnOnJoinGroups() {
        final List<String> def = Collections.emptyList();
        if (config.hasProperty("spawn-on-join")) {
            if (config.isList("spawn-on-join")) {
                return new ArrayList<>(config.getList("spawn-on-join", String.class));
            } else if (config.isBoolean("spawn-on-join")) { // List of [*] to make all groups go to spawn on join.
                // This also maintains backwards compatibility with initial impl of single boolean value.
                return config.getBoolean("spawn-on-join", true) ? Collections.singletonList("*") : def;
            }
            // Take whatever the value is, convert to string and add it to a list as a single value.
            final String val = config.get("spawn-on-join").toString();
            return !val.isEmpty() ? Collections.singletonList(val) : def;
        } else {
            return def;
        }
    }

    @Override
    public List<String> getSpawnOnJoinGroups() {
        return this.spawnOnJoinGroups;
    }

    @Override
    public boolean isUserInSpawnOnJoinGroup(@SuppressWarnings("deprecation") final IUser user) {
        for (final String group : this.spawnOnJoinGroups) {
            if (group.equals("*") || user.inGroup(group)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isTeleportToCenterLocation() {
        return config.getBoolean("teleport-to-center", true);
    }

    private Map<Pattern, Long> _getCommandCooldowns() {
        final CommentedConfigurationNode section = config.getSection("command-cooldowns");
        if (section == null) {
            return null;
        }
        final Map<Pattern, Long> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : ConfigurateUtil.getRawMap(section).entrySet()) {
            String cmdEntry = entry.getKey();
            Object value = entry.getValue();
            Pattern pattern = null;

            /* ================================
             * >> Regex
             * ================================ */
            if (cmdEntry.startsWith("^")) {
                try {
                    pattern = Pattern.compile(cmdEntry.substring(1));
                } catch (final PatternSyntaxException e) {
                    ess.getLogger().warning("Command cooldown error: " + e.getMessage());
                }
            } else {
                // Escape above Regex
                if (cmdEntry.startsWith("\\^")) {
                    cmdEntry = cmdEntry.substring(1);
                }
                final String cmd = cmdEntry
                        .replaceAll("\\*", ".*"); // Wildcards are accepted as asterisk * as known universally.
                try {
                    // This matches arguments, if present, to "ignore" them from the feature.
                    pattern = Pattern.compile(cmd + "( .*)?");
                } catch (final PatternSyntaxException invalid) {
                    ess.getLogger().warning("Command cooldown error: '" + cmdEntry + "' is not a command pattern ("
                            + invalid.getDescription() + ")");
                    continue;
                }
            }

            /* ================================
             * >> Process cooldown value
             * ================================ */
            if (value instanceof String) {
                try {
                    value = Double.parseDouble(value.toString());
                } catch (final NumberFormatException ignored) {
                }
            }
            if (!(value instanceof Number)) {
                ess.getLogger().warning("Command cooldown error: '" + value + "' is not a valid cooldown");
                continue;
            }
            final double cooldown = ((Number) value).doubleValue();
            if (cooldown < 1) {
                ess.getLogger().warning("Command cooldown with very short " + cooldown + " cooldown.");
            }

            result.put(pattern, (long) cooldown * 1000); // convert to milliseconds
        }
        return result;
    }

    @Override
    public boolean isCommandCooldownsEnabled() {
        return commandCooldowns != null;
    }

    @Override
    public long getCommandCooldownMs(final String label) {
        final Entry<Pattern, Long> result = getCommandCooldownEntry(label);
        return result != null ? result.getValue() : -1; // return cooldown in milliseconds
    }

    @Override
    public Entry<Pattern, Long> getCommandCooldownEntry(final String label) {
        if (isCommandCooldownsEnabled()) {
            for (final Entry<Pattern, Long> entry : this.commandCooldowns.entrySet()) {
                // Check if label matches current pattern (command-cooldown in config)
                final boolean matches = entry.getKey().matcher(label).matches();
                if (isDebug()) {
                    ess.getLogger().info(String.format("Checking command '%s' against cooldown '%s': %s", label, entry.getKey(), matches));
                }

                if (matches) {
                    return entry;
                }
            }
        }
        return null;
    }

    @Override
    public boolean isCommandCooldownPersistent(final String label) {
        // TODO: enable per command cooldown specification for persistence.
        return config.getBoolean("command-cooldown-persistence", true);
    }

    private boolean _isNpcsInBalanceRanking() {
        return config.getBoolean("npcs-in-balance-ranking", false);
    }

    @Override
    public boolean isNpcsInBalanceRanking() {
        return npcsInBalanceRanking;
    }

    private NumberFormat _getCurrencyFormat() {
        final String currencyFormatString = config.getString("currency-format", "#,##0.00");

        final String symbolLocaleString = config.getString("currency-symbol-format-locale", null);
        final DecimalFormatSymbols decimalFormatSymbols;
        if (symbolLocaleString != null) {
            decimalFormatSymbols = DecimalFormatSymbols.getInstance(Locale.forLanguageTag(symbolLocaleString));
        } else {
            // Fallback to the JVM's default locale
            decimalFormatSymbols = DecimalFormatSymbols.getInstance(Locale.US);
        }

        final DecimalFormat currencyFormat;
        if (!isUsablePattern(currencyFormatString)) {
            // The validated reload drops this key, but the bare path and the startup read still come through here: one
            // bad pattern must not leave the rest of config.yml unapplied or the currency rendered as a literal.
            Essence.getWrappedLogger().warning("currency-format '" + currencyFormatString
                    + "' cannot format a number; using #,##0.00");
            final DecimalFormat fallback = new DecimalFormat("#,##0.00", decimalFormatSymbols);
            fallback.setRoundingMode(RoundingMode.FLOOR);
            NumberUtil.internalSetPrettyFormat(fallback);
            return fallback;
        }
        currencyFormat = new DecimalFormat(currencyFormatString, decimalFormatSymbols);
        currencyFormat.setRoundingMode(RoundingMode.FLOOR);

        // Updates NumberUtil#PRETTY_FORMAT field so that all of Essence can follow a single format.
        NumberUtil.internalSetPrettyFormat(currencyFormat);
        return currencyFormat;
    }

    @Override
    public NumberFormat getCurrencyFormat() {
        return this.currencyFormat;
    }

    @Override
    public List<EssenceSign> getUnprotectedSignNames() {
        return this.unprotectedSigns;
    }

    private List<EssenceSign> _getUnprotectedSign() {
        final List<EssenceSign> newSigns = new ArrayList<>();

        for (String signName : config.getList("unprotected-sign-names", String.class)) {
            signName = signName.trim().toUpperCase(Locale.ENGLISH);
            if (signName.isEmpty()) {
                continue;
            }
            try {
                newSigns.add(Signs.valueOf(signName).getSign());
            } catch (final Exception ex) {
                ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("unknownItemInList", signName, "unprotected-sign-names")));
            }
        }
        return newSigns;
    }

    @Override
    public boolean isKitAutoEquip() {
        return config.getBoolean("kit-auto-equip", false);
    }

    @Override
    public boolean isPastebinCreateKit() {
        return config.getBoolean("pastebin-createkit", false);
    }

    @Override
    public boolean isUseBetterKits() {
        return config.getBoolean("use-nbt-serialization-in-createkit", false);
    }

    @Override
    public boolean isAllowBulkBuySell() {
        return config.getBoolean("allow-bulk-buy-sell", false);
    }

    @Override
    public boolean isAllowSellNamedItems() {
        return config.getBoolean("allow-selling-named-items", false);
    }

    @Override
    public boolean isAddingPrefixInPlayerlist() {
        return config.getBoolean("add-prefix-in-playerlist", false);
    }

    @Override
    public boolean isAddingSuffixInPlayerlist() {
        return config.getBoolean("add-suffix-in-playerlist", false);
    }

    @Override
    public int getNotifyPlayerOfMailCooldown() {
        return config.getInt("notify-player-of-mail-cooldown", 0);
    }

    @Override
    public int getMotdDelay() {
        return config.getInt("delay-motd", 0);
    }

    @Override
    public boolean isDirectHatAllowed() {
        return config.getBoolean("allow-direct-hat", true);
    }

    @Override
    public boolean isWorldChangeFlyResetEnabled() {
        return config.getBoolean("world-change-fly-reset", true);
    }

    @Override
    public boolean isWorldChangePreserveFlying() {
        return config.getBoolean("world-change-preserve-flying", true);
    }

    @Override
    public boolean isGamemodeChangePreserveFlying() {
        return config.getBoolean("gamemode-change-preserve-flying", false);
    }

    @Override
    public boolean isWorldChangeSpeedResetEnabled() {
        return config.getBoolean("world-change-speed-reset", true);
    }

    private List<String> _getDefaultEnabledConfirmCommands() {
        final List<String> commands = config.getList("default-enabled-confirm-commands", String.class);
        commands.replaceAll(String::toLowerCase);
        return commands;
    }

    @Override
    public List<String> getDefaultEnabledConfirmCommands() {
        return defaultEnabledConfirmCommands;
    }

    @Override
    public boolean isConfirmCommandEnabledByDefault(final String commandName) {
        return getDefaultEnabledConfirmCommands().contains(commandName.toLowerCase());
    }

    private TeleportWhenFreePolicy _getTeleportWhenFreePolicy() {
        // The documented key decides, and the legacy boolean is only its fallback. The other order let a switch the
        // shipped config.yml never mentions silently outrank the one it documents: an operator's edit to
        // 'teleport-when-freed' appeared to do nothing, and 'spawn' - a value that file offers - could not be expressed
        // at all on a server carrying the boolean.
        if (config.hasProperty("teleport-when-freed")) {
            // snakeyaml more like cursedyaml
            final String value = config.getString("teleport-when-freed", "back").replace("false", "off");
            try {
                return TeleportWhenFreePolicy.valueOf(value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new RuntimeException("Invalid value \"" + value + "\" for config option \"teleport-when-freed\"!", e);
            }
        }

        if (config.hasProperty("teleport-back-when-freed-from-jail")) {
            // The boolean a server may still carry from the older key: honoured only while the documented key is absent,
            // so a server that only ever set this one behaves exactly as it did.
            return config.getBoolean("teleport-back-when-freed-from-jail", true) ? TeleportWhenFreePolicy.BACK : TeleportWhenFreePolicy.OFF;
        }

        return TeleportWhenFreePolicy.BACK;
    }

    @Override
    public TeleportWhenFreePolicy getTeleportWhenFreePolicy() {
        return teleportWhenFreePolicy;
    }

    @Override
    public boolean isJailOnlineTime() {
        return config.getBoolean("jail-online-time", false);
    }

    private boolean _isCompassTowardsHomePerm() {
        return config.getBoolean("compass-towards-home-perm", false);
    }

    @Override
    public boolean isCompassTowardsHomePerm() {
        return isCompassTowardsHomePerm;
    }

    private boolean _isAllowWorldInBroadcastworld() {
        return config.getBoolean("allow-world-in-broadcastworld", false);
    }

    @Override
    public boolean isAllowWorldInBroadcastworld() {
        return isAllowWorldInBroadcastworld;
    }

    private String _getItemDbType() {
        final String value = config.getString("item-db-type", "auto").toLowerCase(Locale.ENGLISH);
        if (!"auto".equals(value) && !"json".equals(value) && !"csv".equals(value)) {
            // 'auto' is a real choice here, not a fallback that reads as a fault: the loader takes json to the flat
            // file and csv to the legacy database, and treats every other word as the version-based choice. Naming
            // both halves is what tells a typo apart from a decision.
            this.ess.getLogger().warning("config.yml's 'item-db-type' reads '" + value + "', which is not one of auto, "
                    + "json or csv; using 'auto' - the flat file on 1.13 and later, the legacy database below that");
        }
        return value;
    }

    @Override
    public String getItemDbType() {
        return itemDbType;
    }

    private boolean _allowOldIdSigns() {
        return config.getBoolean("allow-old-id-signs", false);
    }

    @Override
    public boolean allowOldIdSigns() {
        return allowOldIdSigns;
    }

    private boolean _isWaterSafe() {
        final boolean _isWaterSafe = config.getBoolean("is-water-safe", false);
        LocationUtil.setIsWaterSafe(_isWaterSafe);

        return _isWaterSafe;
    }

    @Override
    public boolean isWaterSafe() {
        return isWaterSafe;
    }

    private boolean _isSafeUsermap() {
        return config.getBoolean("safe-usermap-names", true);
    }

    @Override
    public boolean isSafeUsermap() {
        return isSafeUsermap;
    }

    private boolean _logCommandBlockCommands() {
        return config.getBoolean("log-command-block-commands", true);
    }

    @Override
    public boolean logCommandBlockCommands() {
        return logCommandBlockCommands;
    }

    private boolean _logConsoleCommands() {
        return config.getBoolean("log-console-commands", true);
    }

    @Override
    public boolean logConsoleCommands() {
        return logConsoleCommands;
    }

    private Set<Predicate<String>> _getNickBlacklist() {
        final Set<Predicate<String>> blacklist = new HashSet<>();

        config.getList("nick-blacklist", String.class).forEach(entry -> {
            try {
                blacklist.add(Pattern.compile(entry).asPredicate());
            } catch (final PatternSyntaxException e) {
                ess.getLogger().warning("Invalid nickname blacklist regex: " + entry);
            }
        });

        return blacklist;
    }

    @Override
    public Set<Predicate<String>> getNickBlacklist() {
        return nickBlacklist;
    }

    private double _getMaxProjectileSpeed() {
        return config.getDouble("max-projectile-speed", 8);
    }

    @Override
    public double getMaxProjectileSpeed() {
        return maxProjectileSpeed;
    }

    private boolean _isRemovingEffectsOnHeal() {
        return config.getBoolean("remove-effects-on-heal", true);
    }

    @Override
    public boolean isRemovingEffectsOnHeal() {
        return removeEffectsOnHeal;
    }

    @Override
    public boolean isSpawnIfNoHome() {
        return config.getBoolean("spawn-if-no-home", true);
    }

    @Override
    public boolean isConfirmHomeOverwrite() {
        return config.getBoolean("confirm-home-overwrite", false);
    }

    @Override
    public boolean infoAfterDeath() {
        return config.getBoolean("send-info-after-death", false);
    }

    @Override
    public boolean isRespawnAtBed() {
        return config.getBoolean("respawn-at-home-bed", true);
    }

    @Override
    public boolean isUpdateCheckEnabled() {
        return config.getBoolean("update-check", true);
    }

    @Override
    public boolean showZeroBaltop() {
        return config.getBoolean("show-zero-baltop", true);
    }

    @Override
    public String getNickRegex() {
        return config.getString("allowed-nicks-regex", "^[a-zA-Z_0-9§]+$");
    }

    @Override
    public BigDecimal getMultiplier(final User user) {
        BigDecimal multiplier = defaultMultiplier;
        if (multiplierPerms == null) {
            return defaultMultiplier;
        }

        for (final String multiplierPerm : multiplierPerms) {
            if (user.isAuthorized("essence.sell.multiplier." + multiplierPerm)) {
                final BigDecimal value = config.getBigDecimal("sell-multipliers." + multiplierPerm, BigDecimal.ZERO);
                if (value.compareTo(multiplier) > 0) {
                    multiplier = value;
                }
            }
        }

        return multiplier;
    }

    private BigDecimal _getDefaultMultiplier() {
        return config.getBigDecimal("sell-multipliers.default", BigDecimal.ONE);
    }

    private Set<String> _getMultiplierPerms() {
        final CommentedConfigurationNode section = config.getSection("sell-multipliers");
        return section == null ? null : ConfigurateUtil.getKeys(section);
    }

    public int getMaxItemLore() {
        return config.getInt("max-itemlore-lines", 10);
    }

    @Override
    public String getPrimaryColor() {
        return primaryColor;
    }

    private String _getPrimaryColor() {
        final String color = config.getString("message-colors.primary", "#ffaa00");
        final String textColor = _getTagColor(color);
        return textColor != null ? textColor : DEFAULT_PRIMARY_COLOR;
    }

    @Override
    public String getSecondaryColor() {
        return secondaryColor;
    }

    private String _getSecondaryColor() {
        final String color = config.getString("message-colors.secondary", "#ff5555");
        final String textColor = _getTagColor(color);
        return textColor != null ? textColor : DEFAULT_SECONDARY_COLOR;
    }

    private String _getTagColor(final String color) {
        try {
            if (color.startsWith("#") && color.length() == 7 && NumberUtil.isHexadecimal(color.substring(1))) {
                Color.fromRGB(Integer.decode(color));
                return color;
            }

            if (color.length() == 1) {
                return Objects.requireNonNull(AdventureUtil.fromChar(color.charAt(0))).toString();
            }

            return Objects.requireNonNull(NamedTextColor.NAMES.value(color.toLowerCase(Locale.ENGLISH))).toString();
        } catch (NullPointerException | IllegalArgumentException ignored) {
        }
        return null;
    }

    @Override
    public BigDecimal getBaltopMinBalance() {
        return config.getBigDecimal("baltop-requirements.minimum-balance", BigDecimal.ZERO);
    }

    @Override
    public int getBaltopEntryLimit() {
        return config.getInt("baltop-entry-limit", -1);
    }

    @Override
    public long getBaltopMinPlaytime() {
        return config.getLong("baltop-requirements.minimum-playtime", 0);
    }

    /**
     * The configuration files the plugin reloads by itself when they change on disk, named as {@code /essence reload}
     * takes them.
     *
     * <p>Empty is the shipped value and the default for a config that does not name the key: nothing is watched and no
     * thread, watch or task is started, so an operator who never asked for this gets exactly the behaviour of a server
     * that reloads only when someone asks.</p>
     *
     * @return the file names, empty when nothing should be watched
     */
    public List<String> getWatchedConfigFiles() {
        return this.watchedConfigFiles;
    }

    /** Commands where a target selector is never expanded, lower-cased. */
    public List<String> getSelectorDenyList() {
        return lowerCaseAll(config.getList("selectors.deny", String.class));
    }

    /** Command labels owned by other plugins that should accept target selectors, lower-cased. */
    public List<String> getSelectorOtherPlugins() {
        return lowerCaseAll(config.getList("selectors.other-plugins", String.class));
    }

    /** Upper bound on how many rewritten commands a single line may dispatch. */
    public int getSelectorMaxDispatches() {
        final int max = config.getInt("selectors.max-dispatches", 100);
        return max < 1 ? 1 : max;
    }

    private static List<String> lowerCaseAll(final List<String> values) {
        final List<String> result = new ArrayList<>(values.size());
        for (final String value : values) {
            if (value != null) {
                result.add(value.toLowerCase(Locale.ENGLISH));
            }
        }
        return result;
    }

    /**
     * Whether anonymous aggregate metrics are enabled.
     *
     * @return true unless the operator opted out
     */
    public boolean isMetricsEnabled() {
        return config.getBoolean("metrics.enabled", true);
    }

    /**
     * Whether command-family usage may be counted.
     *
     * @return the configured value
     */
    public boolean isMetricsIncludeCommandUsage() {
        return config.getBoolean("metrics.include-command-usage", true);
    }

    /**
     * Whether scale gauges (players, homes, warps, kits, balances) may be sampled.
     *
     * @return the configured value
     */
    public boolean isMetricsIncludeScaleMetrics() {
        return config.getBoolean("metrics.include-scale-metrics", true);
    }

    /**
     * Whether crash reports are sent to Sentry.
     *
     * @return true only when the operator turned reporting on
     */
    public boolean isSentryEnabled() {
        return config.getBoolean("sentry.enabled", false);
    }

    /**
     * The Sentry DSN crash reports are sent to.
     *
     * @return the configured DSN, empty when reporting is not set up
     */
    public String getSentryDsn() {
        final String dsn = config.getString("sentry.dsn", "");
        return dsn == null ? "" : dsn.trim();
    }

    /**
     * Persists the metrics opt-in state.
     *
     * @param enabled the new state
     */
    public void setMetricsEnabled(final boolean enabled) {
        config.setProperty("metrics.enabled", enabled);
        config.save();
    }
}
