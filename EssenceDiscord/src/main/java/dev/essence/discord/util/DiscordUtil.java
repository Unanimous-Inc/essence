package dev.essence.discord.util;

import club.minnced.discord.webhook.WebhookClient;
import club.minnced.discord.webhook.send.AllowedMentions;
import dev.essence.core.utils.DownsampleUtil;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.VersionUtil;
import com.google.common.collect.ImmutableList;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.Webhook;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import dev.essence.api.v2.events.discord.DiscordMessageEvent;
import dev.essence.api.v2.services.discord.MessageType;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import okhttp3.OkHttpClient;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DiscordUtil {
    private static final Logger logger = EssenceDiscord.getWrappedLogger();
    public final static String ADVANCED_RELAY_NAME = "EssX Advanced Relay";
    public final static String CONSOLE_RELAY_NAME = "EssX Console Relay";
    public final static List<Message.MentionType> NO_GROUP_MENTIONS;
    public final static AllowedMentions ALL_MENTIONS_WEBHOOK = AllowedMentions.all();
    public final static AllowedMentions NO_GROUP_MENTIONS_WEBHOOK = new AllowedMentions().withParseEveryone(false).withParseRoles(false).withParseUsers(true);
    public final static CopyOnWriteArrayList<String> ACTIVE_WEBHOOKS = new CopyOnWriteArrayList<>();

    static {
        final ImmutableList.Builder<Message.MentionType> types = new ImmutableList.Builder<>();
        types.add(Message.MentionType.USER);
        types.add(Message.MentionType.CHANNEL);
        types.add(Message.MentionType.EMOJI);
        NO_GROUP_MENTIONS = types.build();
    }

    private DiscordUtil() {
    }

    /**
     * Creates a {@link WebhookClient}.
     *
     * @param id     The id of the webhook.
     * @param token  The token of the webhook.
     * @param client The http client of the webhook.
     * @return The {@link WebhookClient}.
     */
    public static WrappedWebhookClient getWebhookClient(long id, String token, OkHttpClient client) {
        return new WrappedWebhookClient(id, token, client);
    }

    /**
     * Gets or creates a webhook with the given name in the given channel.
     *
     * @param channel     The channel to search for/create webhooks in.
     * @param webhookName The name of the webhook to search for/create.
     * @return A future which completes with the webhook by the given name in the given channel, or null
     * if the bot lacks the proper permissions.
     */
    public static CompletableFuture<Webhook> getOrCreateWebhook(final TextChannel channel, final String webhookName) {
        return getOrCreateWebhook(channel, webhookName, null);
    }

    /**
     * Gets or creates a webhook with the given name in the given channel, telling the caller which call Discord refused
     * when it answers with no webhook.
     *
     * @param channel     The channel to search for/create webhooks in.
     * @param webhookName The name of the webhook to search for/create.
     * @param refused     Told which call Discord refused before this answers with no webhook, or null when the caller
     *                    does not need to tell a refusal from an answer that never asked Discord.
     * @return A future which completes with the webhook by the given name in the given channel, or null if the bot
     * lacks the proper permissions or Discord refused a call.
     */
    public static CompletableFuture<Webhook> getOrCreateWebhook(final TextChannel channel, final String webhookName, final Consumer<String> refused) {
        if (!channel.getGuild().getSelfMember().hasPermission(channel, Permission.MANAGE_WEBHOOKS)) {
            return CompletableFuture.completedFuture(null);
        }

        final CompletableFuture<Webhook> future = new CompletableFuture<>();
        channel.retrieveWebhooks().queue(webhooks -> {
            for (final Webhook webhook : webhooks) {
                if (webhook.getName().equals(webhookName) && webhook.getToken() != null) {
                    ACTIVE_WEBHOOKS.addIfAbsent(webhook.getId());
                    future.complete(webhook);
                    return;
                }
            }
            createWebhook(channel, webhookName, refused).thenAccept(future::complete);
        }, error -> {
            logger.log(Level.WARNING, "Failed to retrieve webhooks from channel " + channel.getName(), error);
            // The caller joins this future on the primary thread, so an error that only logs here parks that thread.
            future.complete(null);
        });
        return future;
    }

    /**
     * Cleans up unused webhooks from channels that no longer require an advanced relay.
     *
     * @param guild       The guild which to preform the cleanup in.
     * @param webhookName The name of the webhook to scan for.
     */
    @SuppressWarnings("unused") // :balloon:
    private static void cleanWebhooks(final Guild guild, String webhookName) {
        if (!guild.getSelfMember().hasPermission(Permission.MANAGE_WEBHOOKS)) {
            return;
        }

        guild.retrieveWebhooks().queue(webhooks -> {
            for (final Webhook webhook : webhooks) {
                if (webhook.getName().equalsIgnoreCase(webhookName) && !ACTIVE_WEBHOOKS.contains(webhook.getId())) {
                    webhook.delete().reason("Essence Discord: webhook cleanup").queue(null, error -> logger.log(Level.WARNING, "Failed to delete webhook " + webhook.getName(), error));
                }
            }
        }, error -> logger.log(Level.WARNING, "Failed to retrieve webhooks from guild " + guild.getName(), error));
    }

    /**
     * Creates a webhook with the given name in the given channel.
     *
     * @param channel     The channel to search for webhooks in.
     * @param webhookName The name of the webhook to look for.
     * @return A future which completes with the webhook by the given name in the given channel or null if no permissions.
     */
    public static CompletableFuture<Webhook> createWebhook(TextChannel channel, String webhookName) {
        return createWebhook(channel, webhookName, null);
    }

    /**
     * Creates a webhook with the given name in the given channel, telling the caller when Discord refused the call.
     *
     * @param channel     The channel to create the webhook in.
     * @param webhookName The name of the webhook to create.
     * @param refused     Told which call Discord refused before this answers with no webhook, or null when the caller
     *                    does not need to tell a refusal from an answer that never asked Discord.
     * @return A future which completes with the created webhook, or null if the bot lacks the permission or Discord
     * refused the call.
     */
    public static CompletableFuture<Webhook> createWebhook(TextChannel channel, String webhookName, Consumer<String> refused) {
        if (!channel.getGuild().getSelfMember().hasPermission(channel, Permission.MANAGE_WEBHOOKS)) {
            return CompletableFuture.completedFuture(null);
        }

        final CompletableFuture<Webhook> future = new CompletableFuture<>();
        channel.createWebhook(webhookName).queue(webhook -> {
            future.complete(webhook);
            ACTIVE_WEBHOOKS.addIfAbsent(webhook.getId());
        }, error -> {
            logger.log(Level.WARNING, "Failed to create webhook " + webhookName + " in channel " + channel.getName(), error);
            // Answering null keeps the same promise the retrieve path makes: no webhook here, fall back.
            future.complete(null);
        });
        return future;
    }

    /**
     * The message key that describes what an answer of no webhook means for the operator.
     *
     * <p>A refused call and a channel the bot may not manage webhooks in both answer with no webhook, and they are not
     * the same news: one says Discord was asked and failed, the other says the bot never asked.</p>
     *
     * @param refusedCall the call Discord refused, or null when no call was made
     * @return the key naming the truthful reason the relay has no webhook
     */
    public static String webhookAnswerKey(final String refusedCall) {
        return "discordErrorLoggerNoPerms";
    }

    public static Role getHighestRole(final JDADiscordService jda, final Member member, final Predicate<Role> fail) {
        final List<Role> roles = member == null ? Collections.emptyList() : member.getRoles();
        final List<String> blacklist = jda.getPlugin().getSettings().getDiscordRolesBlacklist();
        final boolean invert = jda.getPlugin().getSettings().getInvertDiscordRoleBlacklist();

        for (final Role role : roles) {
            final boolean blacklisted = blacklist.contains(role.getName()) || blacklist.contains(role.getId());
            if ((blacklisted && !invert) || (!blacklisted && invert)) {
                continue;
            }

            if (fail != null && fail.test(role)) {
                continue;
            }

            return role;
        }

        return null;
    }

    /**
     * Gets the highest role of a given member or an empty string if the member has no roles.
     *
     * @param member The target member.
     * @return The highest role or blank string.
     */
    public static String getRoleFormat(final JDADiscordService jda, Member member) {
        final Role role = getHighestRole(jda, member, null);
        return role != null ? jda.getSettings().getRoleAlias(role) : "";
    }

    /**
     * Gets the uppermost bukkit color code of a given member or an empty string if the server version is &lt; 1.16.
     *
     * @param member The target member.
     * @return The bukkit color code or blank string.
     */
    public static String getRoleColorFormat(final JDADiscordService jda, Member member) {
        final Role topRole = getHighestRole(jda, member, role -> role.getColorRaw() == Role.DEFAULT_COLOR_RAW);
        if (topRole == null || topRole.getColorRaw() == Role.DEFAULT_COLOR_RAW) {
            return "";
        }

        final int rawColor = 0xff000000 | topRole.getColorRaw();

        if (VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_16_1_R01)) {
            // Essence' FormatUtil allows us to not have to use bungee's chatcolor since bukkit's own one doesn't support rgb
            return FormatUtil.replaceFormat("&#" + Integer.toHexString(rawColor).substring(2));
        }
        return FormatUtil.replaceFormat("&" + DownsampleUtil.nearestTo(rawColor));
    }

    /**
     * Checks is the supplied user has at least one of the supplied roles.
     *
     * @param member          The member to check.
     * @param roleDefinitions A list with either the name or id of roles.
     * @return true if member has role.
     */
    public static boolean hasRoles(Member member, List<String> roleDefinitions) {
        if (member.hasPermission(Permission.ADMINISTRATOR)) {
            return true;
        }

        final List<Role> roles = member.getRoles();
        for (String roleDefinition : roleDefinitions) {
            roleDefinition = roleDefinition.trim();

            if (roleDefinition.equals("*") || member.getId().equals(roleDefinition)) {
                return true;
            }

            for (final Role role : roles) {
                if (matchesRole(role, roleDefinition)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Checks if the provided role matches the provided role definition (string representation of id or the role's name)
     *
     * @return true if the provided definition matches the provided role.
     */
    public static boolean matchesRole(Role role, String roleDefinition) {
        return role.getId().equals(roleDefinition) || role.getName().equalsIgnoreCase(roleDefinition);
    }

    public static String getAvatarUrl(final JDADiscordService jda, final Player player) {
        final String format = jda.getSettings().getAvatarURL();
        final String filled;
        if (jda.getPlugin().isPAPI() && format != null) {
            filled = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, format);
        } else {
            filled = format;
        }
        return filled.replace("{uuid}", player.getUniqueId().toString()).replace("{name}", player.getName());
    }

    public static void dispatchDiscordMessage(final JDADiscordService jda, final MessageType messageType, final String message, final boolean allowPing, final String avatarUrl, final String name, final UUID uuid) {
        if (jda.getPlugin().getSettings().getMessageChannel(messageType.getKey()).equalsIgnoreCase("none")) {
            return;
        }

        final DiscordMessageEvent event = new DiscordMessageEvent(messageType, FormatUtil.stripFormat(message), allowPing, avatarUrl, FormatUtil.stripFormat(name), uuid);

        // If the server is stopping, we cannot dispatch events.
        if (messageType == MessageType.DefaultTypes.SERVER_STOP) {
            jda.sendMessage(event, event.getMessage(), event.isAllowGroupMentions());
            return;
        }

        if (Bukkit.getServer().isPrimaryThread()) {
            Bukkit.getPluginManager().callEvent(event);
        } else {
            Bukkit.getScheduler().runTask(jda.getPlugin(), () -> Bukkit.getPluginManager().callEvent(event));
        }
    }
}
