package dev.essence.discord.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.core.commands.NotEnoughArgumentsException;
import com.vdurmont.emoji.EmojiParser;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.RichCustomEmoji;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.discord.JDADiscordService;
import dev.essence.discord.util.DiscordUtil;
import dev.essence.discord.util.MessageUtil;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Commanddiscordbroadcast extends EssenceCommand {
    public Commanddiscordbroadcast() {
        super("discordbroadcast");
    }

    @Override
    protected void run(Server server, CommandSource sender, String commandLabel, String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        if (!sender.isAuthorized("essence.discordbroadcast." + args[0])) {
            throw new TranslatableException("discordbroadcastPermission", args[0]);
        }

        String message = getFinalArg(args, 1);
        if (!sender.isAuthorized("essence.discordbroadcast.markdown")) {
            message = MessageUtil.sanitizeDiscordMarkdown(message);
        }

        final JDADiscordService jda = this.service();
        final TextChannel channel = this.channel(jda, args[0]);
        if (channel == null) {
            throw new TranslatableException("discordbroadcastInvalidChannel", args[0]);
        }

        if (!channel.canTalk()) {
            throw new TranslatableException("discordNoSendPermission", channel.getName());
        }

        final String named = "#" + EmojiParser.parseToAliases(channel.getName());
        channel.sendMessage(this.render(jda, message))
                .setAllowedMentions(sender.isAuthorized("essence.discordbroadcast.ping") ? null : DiscordUtil.NO_GROUP_MENTIONS)
                // Answered by the API rather than before it: a reply that says the message was sent outruns the only
                // thing that decides whether it was, so a refused broadcast read as a delivered one and nothing
                // recorded the difference.
                .queue(sent -> this.onPrimaryThread(jda, () -> sender.sendTl("discordbroadcastSent", named)),
                        refused -> this.onPrimaryThread(jda, () -> sender.sendTl("discordbroadcastFailed", named,
                                String.valueOf(refused.getMessage()))));
    }

    /** The service this command drives. */
    protected JDADiscordService service() {
        return (JDADiscordService) module;
    }

    /**
     * The channel a broadcast name stands for, or null when it names none.
     *
     * @param jda the service holding the guild
     * @param name the name the operator typed
     * @return the channel, or null
     */
    protected TextChannel channel(final JDADiscordService jda, final String name) {
        return jda.getDefinedChannel(name, false);
    }

    /**
     * The text Discord receives for what the operator typed, with its emotes parsed.
     *
     * @param jda the service holding the emote cache
     * @param message what the operator typed
     * @return the text to send
     */
    protected String render(final JDADiscordService jda, final String message) {
        return jda.parseMessageEmotes(message);
    }

    /**
     * Runs a reply on the primary thread, which is where a reply to a connection belongs and where the API's callbacks
     * are not.
     *
     * @param jda the service carrying the plugin
     * @param reply the answer to send
     */
    protected void onPrimaryThread(final JDADiscordService jda, final Runnable reply) {
        jda.getPlugin().getEss().scheduleSyncDelayedTask(reply);
    }

    @Override
    protected List<String> getTabCompleteOptions(Server server, CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1) {
            final JDADiscordService jda = (JDADiscordService) module;
            final List<String> channels = jda.getSettings().getChannelNames();
            channels.removeIf(s -> !sender.isAuthorized("essence.discordbroadcast." + s));
            return channels;
        } else {
            final String curArg = args[args.length - 1];
            if (!curArg.isEmpty() && curArg.charAt(0) == ':' && (curArg.length() == 1 || curArg.charAt(curArg.length() - 1) != ':')) {
                final JDADiscordService jda = (JDADiscordService) module;
                if (jda.getGuild().getEmojiCache().isEmpty()) {
                    return Collections.emptyList();
                }

                final List<String> completions = new ArrayList<>();
                for (final RichCustomEmoji emote : jda.getGuild().getEmojiCache()) {
                    completions.add(":" + emote.getName() + ":");
                }
                return completions;
            }
        }
        return Collections.emptyList();
    }
}
