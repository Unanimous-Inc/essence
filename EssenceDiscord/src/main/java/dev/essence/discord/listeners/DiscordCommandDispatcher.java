package dev.essence.discord.listeners;

import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import dev.essence.discord.util.DiscordCommandSender;
import dev.essence.discord.util.DiscordUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandException;
import org.jetbrains.annotations.NotNull;

import java.util.logging.Level;
import java.util.logging.Logger;

public class DiscordCommandDispatcher extends ListenerAdapter {
    private final static Logger logger = EssenceDiscord.getWrappedLogger();

    private final JDADiscordService jda;
    private String channelId = null;

    public DiscordCommandDispatcher(JDADiscordService jda) {
        this.jda = jda;
    }

    @Override
    public void onMessageReceived(@NotNull MessageReceivedEvent event) {
        if (event.getMessage().getChannelType() != ChannelType.TEXT) {
            return;
        }

        if (jda.getConsoleWebhook() != null && event.getChannel().getId().equals(channelId)) {
            if ((event.isWebhookMessage() || event.getAuthor().isBot()) && (!jda.getSettings().isConsoleBotCommandRelay() || DiscordUtil.ACTIVE_WEBHOOKS.contains(event.getAuthor().getId()) || event.getAuthor().getId().equals(event.getGuild().getSelfMember().getId()))) {
                return;
            }

            final String command = event.getMessage().getContentRaw();
            Bukkit.getScheduler().runTask(jda.getPlugin(), () -> {
                try {
                    Bukkit.dispatchCommand(new DiscordCommandSender(jda, Bukkit.getConsoleSender(), message ->
                            event.getMessage().reply(message).queue()).getSender(), command);
                } catch (final CommandException e) {
                    // Check if this is a vanilla command, in which case we have to use a vanilla command sender :(
                    if (!isVanillaListenerFailure(e)) {
                        reportDispatchFailure(event, command, e);
                        return;
                    }
                    try {
                        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                    } catch (final CommandException vanilla) {
                        reportDispatchFailure(event, command, vanilla);
                    }
                }
            });
        }
    }

    private static boolean isVanillaListenerFailure(final CommandException error) {
        return error.getMessage() != null && error.getMessage().contains("a vanilla command listener")
                || error.getCause() != null && error.getCause().getMessage() != null
                && error.getCause().getMessage().contains("a vanilla command listener");
    }

    /**
     * Answers a command the server could not run at all, to the person who typed it and to the log.
     *
     * <p>Both dispatch attempts are covered: the command may fail through the Discord sender and again through the
     * vanilla fallback. Without this the failure was rethrown inside the scheduler, so it reached the server log and
     * nothing else - the person who typed the command in Discord watched it do nothing.</p>
     */
    private void reportDispatchFailure(final MessageReceivedEvent event, final String command, final Throwable error) {
        logger.log(Level.WARNING, "A console command relayed from Discord could not be run: channel "
                + event.getChannel().getId() + ", author " + event.getAuthor().getName() + ", command \"" + command
                + "\"", error);
        event.getMessage().reply("That command could not be run: " + command).queue(null,
                failure -> logger.log(Level.WARNING, "Could not answer the Discord message that failed to run a command",
                        failure));
    }

    public void setChannelId(String channelId) {
        this.channelId = channelId;
    }
}
