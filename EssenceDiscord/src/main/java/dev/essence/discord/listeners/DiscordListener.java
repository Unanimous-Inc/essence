package dev.essence.discord.listeners;

import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.StringUtil;
import com.vdurmont.emoji.EmojiParser;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import dev.essence.legacy.api.IUser;
import dev.essence.api.v2.events.discord.DiscordRelayEvent;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import dev.essence.discord.interactions.InteractionChannelImpl;
import dev.essence.discord.interactions.InteractionMemberImpl;
import dev.essence.discord.util.DiscordUtil;
import dev.essence.discord.util.MessageUtil;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public class DiscordListener extends ListenerAdapter {
    private final static Logger logger = EssenceDiscord.getWrappedLogger();

    private final JDADiscordService plugin;

    public DiscordListener(JDADiscordService plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onMessageReceived(@NotNull MessageReceivedEvent event) {
        if (event.getMessage().getChannelType() != ChannelType.TEXT) {
            return;
        }

        if (event.getAuthor().isBot() && !event.isWebhookMessage() && (!plugin.getSettings().isShowBotMessages() || event.getAuthor().getId().equals(plugin.getJda().getSelfUser().getId()))) {
            return;
        }

        if (event.isWebhookMessage() && (!plugin.getSettings().isShowWebhookMessages() || DiscordUtil.ACTIVE_WEBHOOKS.contains(event.getAuthor().getId()))) {
            return;
        }

        // Get list of channel names that have this channel id mapped
        final List<String> keys = plugin.getPlugin().getSettings().getKeysFromChannelId(event.getChannel().getIdLong());
        if (keys == null || keys.size() == 0) {
            if (plugin.isDebug()) {
                logger.log(Level.INFO, "Skipping message due to no channel keys for id " + event.getChannel().getIdLong() + "!");
            }
            return;
        }

        final User user = event.getAuthor();
        final Member member = event.getMember();
        final String effectiveName = member == null ? event.getAuthor().getName() : member.getEffectiveName();
        final Message message = event.getMessage();

        if (!plugin.getSettings().getDiscordFilters().isEmpty()) {
            for (final Pattern pattern : plugin.getSettings().getDiscordFilters()) {
                if (pattern.matcher(message.getContentDisplay()).find()) {
                    if (plugin.isDebug()) {
                        logger.log(Level.INFO, "Skipping message " + message.getId() + " with content, \"" + message.getContentDisplay() + "\" as it matched the filter!");
                    }
                    return;
                }
            }
        }

        final StringBuilder messageBuilder = new StringBuilder(message.getContentDisplay());
        if (plugin.getPlugin().getSettings().isShowDiscordAttachments()) {
            for (final Message.Attachment attachment : message.getAttachments()) {
                messageBuilder.append(" ").append(attachment.getUrl());
            }
        }

        // Strip message
        final String strippedMessage = StringUtil.abbreviate(
                messageBuilder.toString()
                        .replace(plugin.getSettings().isChatFilterNewlines() ? '\n' : ' ', ' ')
                        .trim(), plugin.getSettings().getChatDiscordMaxLength());

        // Apply or strip color formatting
        final String finalMessage = member == null || DiscordUtil.hasRoles(member, plugin.getPlugin().getSettings().getPermittedFormattingRoles()) ?
                FormatUtil.replaceFormat(strippedMessage) : FormatUtil.stripFormat(strippedMessage);

        // Don't send blank messages
        if (finalMessage.trim().length() == 0) {
            if (plugin.isDebug()) {
                logger.log(Level.INFO, "Skipping finalized empty message " + message.getId());
            }
            return;
        }

        String formattedMessage = EmojiParser.parseToAliases(MessageUtil.formatMessage(plugin.getPlugin().getSettings().getDiscordToMcFormat(),
                event.getChannel().getName(), user.getName(), user.getDiscriminator(), user.getAsTag(),
                effectiveName, DiscordUtil.getRoleColorFormat(plugin, member), finalMessage, DiscordUtil.getRoleFormat(plugin, member)), EmojiParser.FitzpatrickAction.REMOVE);

        for (final String group : keys) {
            if (plugin.getSettings().getRelayToConsoleList().contains(group)) {
                logger.info(formattedMessage);
                break;
            }
        }

        final List<IUser> viewers = new ArrayList<>();
        for (final IUser essUser : plugin.getPlugin().getEss().getOnlineUsers()) {
            for (final String group : keys) {
                final String perm = "essence.discord.receive." + group;
                final boolean primaryOverride = plugin.getSettings().isAlwaysReceivePrimary() && group.equalsIgnoreCase("primary");
                if (primaryOverride || (essUser.isPermissionSet(perm) && essUser.isAuthorized(perm))) {
                    viewers.add(essUser);
                    break;
                }
            }
        }
        // Do not create the event specific objects if there are no listeners
        if (DiscordRelayEvent.getHandlerList().getRegisteredListeners().length != 0) {
            final DiscordRelayEvent relayEvent = new DiscordRelayEvent(
                    new InteractionMemberImpl(member), new InteractionChannelImpl(event.getGuildChannel()),
                    Collections.unmodifiableList(keys), event.getMessage().getContentRaw(), formattedMessage, viewers);
            Bukkit.getPluginManager().callEvent(relayEvent);
            if (relayEvent.isCancelled()) {
                return;
            }
            formattedMessage = relayEvent.getFormattedMessage();
        }

        for (final IUser essUser : viewers) {
            essUser.sendMessage(formattedMessage);
        }
        dev.essence.core.metrics.MetricsAccess.increment(plugin.getPlugin().getEss(), dev.essence.core.metrics.MetricsCatalog.KEY_DISCORD_TO_MC);
    }
}
