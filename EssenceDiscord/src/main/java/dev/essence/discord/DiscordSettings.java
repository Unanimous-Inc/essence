package dev.essence.discord;

import dev.essence.core.IConf;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.utils.FormatUtil;
import net.dv8tion.jda.api.OnlineStatus;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Role;
import dev.essence.api.v2.ChatType;
import dev.essence.discord.util.MessageUtil;
import org.apache.logging.log4j.Level;
import org.bukkit.entity.Player;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static dev.essence.core.I18n.tlLiteral;

public class DiscordSettings implements IConf {
    private final EssenceConfiguration config;
    private final EssenceDiscord plugin;

    private final Map<String, Long> nameToChannelIdMap = new HashMap<>();
    private final Map<Long, List<String>> channelIdToNamesMap = new HashMap<>();

    private OnlineStatus status;
    private Activity statusActivity;

    private List<Pattern> discordFilter;
    private Map<String, String> roleAliases;

    private MessageFormat consoleFormat;
    private Level consoleLogLevel;
    private List<Pattern> consoleFilter;

    private MessageFormat discordToMcFormat;
    private MessageFormat tempMuteFormat;
    private MessageFormat tempMuteReasonFormat;
    private MessageFormat permMuteFormat;
    private MessageFormat permMuteReasonFormat;
    private MessageFormat unmuteFormat;
    private MessageFormat kickFormat;
    private MessageFormat pmToDiscordFormat;

    public DiscordSettings(EssenceDiscord plugin) {
        this.plugin = plugin;
        this.config = new EssenceConfiguration(new File(plugin.getDataFolder(), "config.yml"), "/config.yml", EssenceDiscord.class);
        reloadConfig();
    }

    public String getBotToken() {
        return config.getString("token", "");
    }

    // #easteregg
    public String getHttpProxyServer() {
        return config.getString("http-proxy-server", "");
    }

    public long getGuildId() {
        final Object raw = config.get("guild");
        final long guildId = discordIdOf(raw);
        if (guildId == 0L && !isBlankDiscordId(raw)) {
            plugin.getLogger().warning("config.yml: guild '" + raw + "' is not a server ID (a number of 17 to 19"
                    + " digits), so the plugin reads it as 0 and will not connect");
        }
        return guildId;
    }

    public String getDiscordUrl() {
        return config.getString("discord-url", "https://discord.gg/invite-code");
    }

    public long getPrimaryChannelId() {
        return config.getLong("channels.primary", 0);
    }

    public long getChannelId(String key) {
        try {
            return Long.parseLong(key);
        } catch (NumberFormatException ignored) {
            return nameToChannelIdMap.getOrDefault(key, 0L);
        }
    }

    /**
     * The Discord id a configured value names.
     *
     * <p>A Discord id is a number of 17 to 19 digits - {@code 10^16} is the first 17-digit value, and a {@code long}
     * cannot exceed 19 digits - so a value is read only when it is exactly that: a number at or above that floor, or
     * text that is digits and nothing else of that length. One coercion with one predicate, shared by every id this class
     * reads, so {@code guild} and {@code channels.*} cannot drift apart: a {@code #mention}, a name, a short number and a
     * digit string of the wrong length are all read as 0, which the caller reports rather than routing somewhere the
     * operator did not ask for.</p>
     *
     * @param raw the configured value as the YAML parsed it
     * @return the id it names, or 0 when it names none
     */
    private static long discordIdOf(final Object raw) {
        if (raw instanceof Number) {
            final long value = ((Number) raw).longValue();
            return value >= 10000000000000000L ? value : 0L;
        }
        if (!(raw instanceof String)) {
            return 0L;
        }
        final String text = ((String) raw).trim();
        if (text.length() < 17 || text.length() > 19) {
            return 0L;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return 0L;
            }
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException beyondLong) {
            return 0L;
        }
    }

    /**
     * Whether a value the read answered 0 for is the placeholder the shipped file documents rather than a mistake.
     *
     * <p>{@code config.yml} gives {@code guild} and every channel {@code 000000000000000000} and tells the operator to
     * replace it, so the zeros mean "not configured" and must not be reported as a wrong id on a fresh install. Nothing
     * else is excused: an empty value is still a value nobody can use.</p>
     *
     * @param raw the configured value as the YAML parsed it
     * @return true for a zero written as a number or as nothing but zeros
     */
    private static boolean isBlankDiscordId(final Object raw) {
        if (raw instanceof Number) {
            return ((Number) raw).longValue() == 0L;
        }
        if (!(raw instanceof String)) {
            return false;
        }
        final String text = ((String) raw).trim();
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) != '0') {
                return false;
            }
        }
        return !text.isEmpty();
    }

    public List<String> getChannelNames() {
        return new ArrayList<>(nameToChannelIdMap.keySet());
    }

    public List<String> getKeysFromChannelId(long channelId) {
        return channelIdToNamesMap.get(channelId);
    }

    public String getMessageChannel(String key) {
        return config.getString("message-types." + key, "none");
    }

    public boolean isShowDiscordAttachments() {
        return config.getBoolean("show-discord-attachments", true);
    }

    public List<String> getDiscordRolesBlacklist() {
        return config.getList("discord-role-blacklist", String.class);
    }

    public Boolean getInvertDiscordRoleBlacklist() {
        return config.getBoolean("invert-discord-role-blacklist", false);
    }

    public String getRoleAlias(final Role role) {
        return roleAliases.getOrDefault(role.getId(), roleAliases.getOrDefault(role.getName(), role.getName()));
    }

    public List<String> getPermittedFormattingRoles() {
        return config.getList("permit-formatting-roles", String.class);
    }

    public OnlineStatus getStatus() {
        return status;
    }

    public Activity getStatusActivity() {
        return statusActivity;
    }

    public boolean isAlwaysReceivePrimary() {
        return config.getBoolean("always-receive-primary", false);
    }

    public boolean isUseEssenceEvents() {
        return config.getBoolean("use-essence-events", false);
    }

    public int getChatDiscordMaxLength() {
        return config.getInt("chat.discord-max-length", 2000);
    }

    public boolean isChatFilterNewlines() {
        return config.getBoolean("chat.filter-newlines", true);
    }

    public List<Pattern> getDiscordFilters() {
        return discordFilter;
    }

    public boolean isShowWebhookMessages() {
        return config.getBoolean("chat.show-webhook-messages", false);
    }

    public boolean isShowBotMessages() {
        return config.getBoolean("chat.show-bot-messages", false);
    }

    public boolean isShowAllChat() {
        return config.getBoolean("chat.show-all-chat", false);
    }

    public List<String> getRelayToConsoleList() {
        return config.getList("chat.relay-to-console", String.class);
    }

    public String getConsoleChannelDef() {
        return config.getString("console.channel", "none");
    }

    public MessageFormat getConsoleFormat() {
        return consoleFormat;
    }

    public String getConsoleWebhookName() {
        return config.getString("console.webhook-name", "Essence Console Relay");
    }

    public boolean isConsoleCommandRelay() {
        return config.getBoolean("console.command-relay", false);
    }

    public boolean isConsoleBotCommandRelay() {
        return config.getBoolean("console.bot-command-relay", false);
    }

    public Level getConsoleLogLevel() {
        return consoleLogLevel;
    }

    public List<Pattern> getConsoleFilters() {
        return consoleFilter;
    }

    public int getConsoleSkipDelay() {
        return config.getInt("console.skip-delay", 2);
    }

    public boolean isShowAvatar() {
        return config.getBoolean("show-avatar", false);
    }

    public boolean isShowName() {
        return config.getBoolean("show-name", false);
    }

    public boolean isShowDisplayName() {
        return config.getBoolean("show-displayname", false);
    }

    protected boolean isCustomBotName() {
        if (isShowName() || isShowDisplayName()) {
            return true;
        }

        final String format = getFormatString("mc-to-discord-name-format");

        return format != null && !format.isEmpty() && !format.equals("{botname}");
    }

    public String getAvatarURL() {
        return config.getString("avatar-url", "https://crafthead.net/helm/{uuid}");
    }

    public boolean isVanishFakeJoinLeave() {
        return config.getBoolean("vanish-fake-join-leave", true);
    }

    public boolean isVanishHideMessages() {
        return config.getBoolean("vanish-hide-messages", true);
    }

    // General command settings

    public boolean isCommandEnabled(String command) {
        return config.getBoolean("commands." + command + ".enabled", true);
    }

    public boolean isCommandEphemeral(String command) {
        return config.getBoolean("commands." + command + ".hide-command", true);
    }

    public List<String> getCommandSnowflakes(String command) {
        if (config.isList("commands." + command + ".allowed-roles")) {
            return config.getList("commands." + command + ".allowed-roles", String.class);
        }
        return null;
    }

    public List<String> getCommandAdminSnowflakes(String command) {
        return config.getList("commands." + command + ".admin-roles", String.class);
    }

    // Message formats

    public MessageFormat getDiscordToMcFormat() {
        return discordToMcFormat;
    }

    public MessageFormat getMcToDiscordFormat(Player player) {
        return getMcToDiscordFormat(player, ChatType.UNKNOWN);
    }

    public MessageFormat getMcToDiscordFormat(Player player, ChatType chatType) {
        final String format = getFormatString(getMcToDiscordFormatKey(chatType));
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, getMcToDiscordDefaultFormat(chatType), false,
                "username", "displayname", "message", "world", "prefix", "suffix");
    }

    private String getMcToDiscordFormatKey(ChatType chatType) {
        switch (chatType) {
            case LOCAL:
                return "mc-to-discord-local";
            case QUESTION:
                return "mc-to-discord-question";
            case SHOUT:
                return "mc-to-discord-shout";
            default:
                return "mc-to-discord";
        }
    }

    private String getMcToDiscordDefaultFormat(ChatType chatType) {
        switch (chatType) {
            case LOCAL:
                return "**[Local]** {displayname}: {message}";
            case QUESTION:
                return "**[Question]** {displayname}: {message}";
            case SHOUT:
                return "**[Shout]** {displayname}: {message}";
            default:
                return "{displayname}: {message}";
        }
    }

    public String getLegacyNameFormat() {
        // For compatibility with old configs
        if (isShowDisplayName()) {
            return "{displayname}";
        } else if (isShowName()) {
            return "{username}";
        } else {
            // Will default to "{botname}" in the format
            return null;
        }
    }

    public MessageFormat getMcToDiscordNameFormat(Player player) {
        String format = getFormatString("mc-to-discord-name-format");
        if (format == null) {
            format = getLegacyNameFormat();
        }
        final String filled;

        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }

        return generateMessageFormat(filled, "{botname}", false,
                "username", "displayname", "world", "prefix", "suffix", "botname");

    }

    public MessageFormat getTempMuteFormat() {
        return tempMuteFormat;
    }

    public MessageFormat getTempMuteReasonFormat() {
        return tempMuteReasonFormat;
    }

    public MessageFormat getPermMuteFormat() {
        return permMuteFormat;
    }

    public MessageFormat getPermMuteReasonFormat() {
        return permMuteReasonFormat;
    }

    public MessageFormat getUnmuteFormat() {
        return unmuteFormat;
    }

    public MessageFormat getJoinFormat(Player player) {
        final String format = getFormatString("join");
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, ":arrow_right: {displayname} has joined!", false,
                "username", "displayname", "joinmessage", "online", "unique");
    }

    public MessageFormat getFirstJoinFormat(Player player) {
        final String format = getFormatString("first-join");
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, ":arrow_right: :first_place: {displayname} has joined the server for the first time!", false,
                "username", "displayname", "joinmessage", "online", "unique");
    }

    public MessageFormat getQuitFormat(Player player) {
        final String format = getFormatString("quit");
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, ":arrow_left: {displayname} has left!", false,
                "username", "displayname", "quitmessage", "online", "unique");
    }

    public MessageFormat getDeathFormat(Player player) {
        final String format = getFormatString("death");
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, ":skull: {deathmessage}", false,
                "username", "displayname", "deathmessage");
    }

    public MessageFormat getAfkFormat(Player player) {
        final String format = getFormatString("afk");
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, ":person_walking: {displayname} is now AFK!", false,
                "username", "displayname");
    }

    public MessageFormat getUnAfkFormat(Player player) {
        final String format = getFormatString("un-afk");
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, ":keyboard: {displayname} is no longer AFK!", false,
                "username", "displayname");
    }

    public MessageFormat getAdvancementFormat(Player player) {
        final String format = getFormatString("advancement");
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, ":medal: {displayname} has completed the advancement **{advancement}**!", false,
                "username", "displayname", "advancement");
    }

    public MessageFormat getActionFormat(Player player) {
        final String format = getFormatString("action");
        final String filled;
        if (plugin.isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return generateMessageFormat(filled, ":person_biking: {displayname} *{action}*", false,
                "username", "displayname", "action");
    }

    public String getStartMessage() {
        final MessageFormat format = generateMessageFormat(getFormatString("server-start"), ":white_check_mark: The server has started in {starttimeseconds} seconds!", false,
                "starttimeseconds");
        return MessageUtil.formatMessage(format,
                // measures time since the JVM started and converts it to seconds
                String.format("%.2f", (float)Math.abs(ManagementFactory.getRuntimeMXBean().getStartTime() - System.currentTimeMillis()) / 1000)
        );
    }

    public String getStopMessage() {
        return config.getString("messages.server-stop", ":octagonal_sign: The server has stopped!");
    }

    public MessageFormat getKickFormat() {
        return kickFormat;
    }

    public MessageFormat getPmToDiscordFormat() {
        return pmToDiscordFormat;
    }

    private String getFormatString(String node) {
        final String pathPrefix = node.startsWith(".") ? "" : "messages.";
        return config.getString(pathPrefix + (pathPrefix.isEmpty() ? node.substring(1) : node), null);
    }

    private MessageFormat generateMessageFormat(String content, String defaultStr, boolean format, String... arguments) {
        content = content == null ? defaultStr : content;
        content = format ? FormatUtil.replaceFormat(content) : FormatUtil.stripFormat(content);
        content = content.replace("'", "''");
        for (int i = 0; i < arguments.length; i++) {
            content = content.replace("{" + arguments[i] + "}", "{" + i + "}");
            content = content.replace("{" + arguments[i].toUpperCase() + "}", "{" + i + "}");
        }
        content = content.replaceAll("\\{([^0-9]+)}", "'{$1}'");
        return new MessageFormat(content);
    }

    @Override
    public void reloadConfig() {
        if (plugin.isInvalidStartup()) {
            plugin.getLogger().warning(plugin.getEss().getAdventureFacet().miniToLegacy(tlLiteral("discordReloadInvalid")));
            return;
        }

        config.load();

        // Build channel maps
        nameToChannelIdMap.clear();
        channelIdToNamesMap.clear();
        final Map<String, Object> section = ConfigurateUtil.getRawMap(config, "channels");
        for (Map.Entry<String, Object> entry : section.entrySet()) {
            final long value = discordIdOf(entry.getValue());
            if (value != 0L) {
                nameToChannelIdMap.put(entry.getKey(), value);
                channelIdToNamesMap.computeIfAbsent(value, o -> new ArrayList<>()).add(entry.getKey());
            } else if (!isBlankDiscordId(entry.getValue())) {
                plugin.getLogger().warning("config.yml: channels." + entry.getKey() + " '" + entry.getValue()
                        + "' is not a channel ID (a number of 17 to 19 digits), so the plugin reads it as 0 and falls"
                        + " back to the primary channel");
            }
        }

        // Presence stuff
        final String presenceStatus = config.getString("presence.status", "online");
        status = OnlineStatus.fromKey(presenceStatus);
        if (status == OnlineStatus.UNKNOWN) {
            plugin.getLogger().warning("config.yml: presence.status '" + presenceStatus + "' is not a Discord status"
                    + " (expected 'online', 'idle', 'dnd' or 'invisible'), so the bot is shown as online instead");
            status = OnlineStatus.ONLINE;
        }

        final String configuredActivity = config.getString("presence.activity", "playing").trim();
        final String activity = configuredActivity.toUpperCase().replace("CUSTOM_STATUS", "DEFAULT");
        statusActivity = null;
        Activity.ActivityType activityType = null;
        try {
            if (!activity.equals("NONE")) {
                activityType = Activity.ActivityType.valueOf(activity);
            }
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("config.yml: presence.activity '" + configuredActivity + "' is not a Discord"
                    + " activity (expected 'playing', 'listening', 'watching', 'competing' or 'none'), so the bot is"
                    + " shown as playing instead");
            activityType = Activity.ActivityType.PLAYING;
        }
        if (activityType != null) {
            statusActivity = Activity.of(activityType, config.getString("presence.message", "Minecraft"));
        }

        if (config.isList("chat.discord-filter")) {
            final List<Pattern> filters = new ArrayList<>();
            for (final String chatFilterString : config.getList("chat.discord-filter", String.class)) {
                if (chatFilterString != null && !chatFilterString.trim().isEmpty()) {
                    try {
                        filters.add(Pattern.compile(chatFilterString));
                    } catch (PatternSyntaxException e) {
                        plugin.getLogger().log(java.util.logging.Level.WARNING, "Invalid pattern for \"chat.discord-filter\": " + e.getMessage());
                    }
                }
            }
            discordFilter = Collections.unmodifiableList(filters);
        } else {
            try {
                final String chatFilter = config.getString("chat.discord-filter", null);
                if (chatFilter != null && !chatFilter.trim().isEmpty()) {
                    discordFilter = Collections.singletonList(Pattern.compile(chatFilter));
                } else {
                    discordFilter = Collections.emptyList();
                }
            } catch (PatternSyntaxException e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Invalid pattern for \"chat.discord-filter\": " + e.getMessage());
                discordFilter = Collections.emptyList();
            }
        }

        final Map<String, String> roleAliases = new HashMap<>();

        for (Map.Entry<String, String> entry : config.getStringMap("discord-roles-aliases").entrySet()) {
            roleAliases.put(entry.getKey(), FormatUtil.replaceFormat(entry.getValue()));
        }
        this.roleAliases = roleAliases;

        final String configuredLevel = config.getString("console.log-level", null);
        consoleLogLevel = Level.toLevel(configuredLevel, null);
        if (consoleLogLevel == null) {
            if (configuredLevel != null && !configuredLevel.trim().isEmpty()) {
                plugin.getLogger().warning("config.yml: console.log-level '" + configuredLevel + "' is not a log level"
                        + " (a level name such as 'DEBUG', 'INFO', 'WARN' or 'ERROR'), so the console relay uses INFO"
                        + " instead");
            }
            consoleLogLevel = Level.INFO;
        }

        if (config.isList("console.console-filter")) {
            final List<Pattern> filters = new ArrayList<>();
            for (final String filterString : config.getList("console.console-filter", String.class)) {
                if (filterString != null && !filterString.trim().isEmpty()) {
                    try {
                        filters.add(Pattern.compile(filterString));
                    } catch (PatternSyntaxException e) {
                        plugin.getLogger().log(java.util.logging.Level.WARNING, "Invalid pattern for \"console.log-level\": " + e.getMessage());
                    }
                }
            }
            consoleFilter = Collections.unmodifiableList(filters);
        } else {
            try {
                final String cFilter = config.getString("console.console-filter", null);
                if (cFilter != null && !cFilter.trim().isEmpty()) {
                    consoleFilter = Collections.singletonList(Pattern.compile(cFilter));
                } else {
                    consoleFilter = Collections.emptyList();
                }
            } catch (PatternSyntaxException e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Invalid pattern for \"console.log-level\": " + e.getMessage());
                consoleFilter = Collections.emptyList();
            }
        }

        consoleFormat = generateMessageFormat(getFormatString(".console.format"), "[{timestamp} {level}] {message}", false,
                "timestamp", "level", "message");

        discordToMcFormat = generateMessageFormat(getFormatString("discord-to-mc"), "&6[#{channel}] &3{fullname}&7: &f{message}", true,
                "channel", "username", "discriminator", "fullname", "nickname", "color", "message", "role");
        unmuteFormat = generateMessageFormat(getFormatString("unmute"), "{displayname} unmuted.", false, "username", "displayname");
        tempMuteFormat = generateMessageFormat(getFormatString("temporary-mute"), "{controllerdisplayname} has muted player {displayname} for {time}.", false,
                "username", "displayname", "controllername", "controllerdisplayname", "time");
        permMuteFormat = generateMessageFormat(getFormatString("permanent-mute"), "{controllerdisplayname} permanently muted {displayname}.", false,
                "username", "displayname", "controllername", "controllerdisplayname");
        tempMuteReasonFormat = generateMessageFormat(getFormatString("temporary-mute-reason"), "{controllerdisplayname} has muted player {displayname} for {time}. Reason: {reason}.", false,
                "username", "displayname", "controllername", "controllerdisplayname", "time", "reason");
        permMuteReasonFormat = generateMessageFormat(getFormatString("permanent-mute-reason"), "{controllerdisplayname} has muted player {displayname}. Reason: {reason}.", false,
                "username", "displayname", "controllername", "controllerdisplayname", "reason");
        kickFormat = generateMessageFormat(getFormatString("kick"), "{displayname} was kicked with reason: {reason}", false,
                "username", "displayname", "reason");
        pmToDiscordFormat = generateMessageFormat(getFormatString("pms-to-discord"), "[SocialSpy] {sender-username} -> {receiver-username}: {message}", false,
                "sender-username", "sender-displayname", "receiver-username", "receiver-displayname", "message");

        plugin.onReload();
    }
}
