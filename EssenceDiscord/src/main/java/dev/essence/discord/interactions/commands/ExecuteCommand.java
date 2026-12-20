package dev.essence.discord.interactions.commands;

import dev.essence.api.v2.services.discord.InteractionCommandArgument;
import dev.essence.api.v2.services.discord.InteractionCommandArgumentType;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.discord.JDADiscordService;
import dev.essence.discord.interactions.InteractionCommandImpl;
import dev.essence.discord.util.DiscordCommandSender;
import dev.essence.discord.util.MessageUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandException;

import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class ExecuteCommand extends InteractionCommandImpl {
    public ExecuteCommand(JDADiscordService jda) {
        super(jda, "execute", tlLiteral("discordCommandExecuteDescription"));
        addArgument(new InteractionCommandArgument("command", tlLiteral("discordCommandExecuteArgumentCommand"), InteractionCommandArgumentType.STRING, true));
    }

    @Override
    public void onCommand(final InteractionEvent event) {
        final String command = event.getStringArgument("command");
        event.replyTl("discordCommandExecuteReply", command);
        Bukkit.getScheduler().runTask(jda.getPlugin(), () -> {
            try {
                try {
                    Bukkit.dispatchCommand(new DiscordCommandSender(jda, Bukkit.getConsoleSender(), message -> event.reply(MessageUtil.sanitizeDiscordMarkdown(message))).getSender(), command);
                } catch (CommandException e) {
                    // Check if this is a vanilla command, in which case we have to use a vanilla command sender :(
                    if (e.getMessage().contains("a vanilla command listener") || (e.getCause() != null && e.getCause().getMessage().contains("a vanilla command listener"))) {
                        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                        return;
                    }
                    // Something unrelated, should error out here
                    throw e;
                }
            } catch (RuntimeException failed) {
                answerFailure(event, command, failed);
            }
        });
    }

    /**
     * Tells the Discord user that the command it was promised is running threw, and keeps the console record.
     *
     * <p>The reply above already claims the command is executing; a throw from the dispatch only reaches the scheduler's
     * own log, so the person who asked for the command is the one reader never told it failed.</p>
     *
     * @param event the interaction to answer
     * @param command the command that failed
     * @param failed the throw the dispatch left behind
     */
    private void answerFailure(final InteractionEvent event, final String command, final RuntimeException failed) {
        final String reason = failed.getMessage() == null ? failed.getClass().getSimpleName() : failed.getMessage();
        event.replyTl("errorWithMessage", reason);
        jda.getPlugin().getLogger().log(Level.SEVERE, "A Discord /execute command failed: /" + command, failed);
    }
}
