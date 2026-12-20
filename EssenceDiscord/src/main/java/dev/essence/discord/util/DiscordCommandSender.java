package dev.essence.discord.util;

import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.VersionUtil;
import dev.essence.legacy.provider.providers.BukkitSenderProvider;
import dev.essence.legacy.provider.providers.PaperCommandSender;
import dev.essence.discord.JDADiscordService;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.scheduler.BukkitTask;

/**
 * Buffers what a command prints and hands it to Discord in batches, rather than one message per line.
 *
 * <p>The buffer is flushed by a repeating async task started in the constructor: once a second it sends whatever has
 * accumulated, and it cancels itself only after twenty seconds have passed without a line. That window is deliberate -
 * a command that answers from the async pool prints after {@code dispatchCommand} has returned, and cutting the timer
 * at the end of the dispatch would drop those lines - so the timer is expected to outlive the command that started it.
 * A test that dispatches through this class therefore leaves one queued timer behind, and neither settles it nor
 * cancels it: MockBukkit's paper scheduler task refuses {@code cancel()} by aborting the test.</p>
 */
public class DiscordCommandSender {
    private final CommandSender sender;
    private BukkitTask task;
    private String responseBuffer = "";
    private long lastTime = System.currentTimeMillis();

    public DiscordCommandSender(JDADiscordService jda, ConsoleCommandSender sender, CmdCallback callback) {
        final BukkitSenderProvider.MessageHook hook = message -> {
            responseBuffer = responseBuffer + (responseBuffer.isEmpty() ? "" : "\n") + MessageUtil.sanitizeDiscordMarkdown(FormatUtil.stripFormat(message));
            lastTime = System.currentTimeMillis();
        };
        this.sender = getCustomSender(sender, hook);

        task = Bukkit.getScheduler().runTaskTimerAsynchronously(jda.getPlugin(), () -> {
            if (!responseBuffer.isEmpty() && System.currentTimeMillis() - lastTime >= 1000) {
                callback.onMessage(responseBuffer);
                responseBuffer = "";
                lastTime = System.currentTimeMillis();
                return;
            }

            if (System.currentTimeMillis() - lastTime >= 20000) {
                task.cancel();
            }
        }, 0, 20);
    }

    private CommandSender getCustomSender(final ConsoleCommandSender consoleSender, final BukkitSenderProvider.MessageHook hook) {
        if (VersionUtil.isPaper() && VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_16_5_R01)) {
            if (PaperCommandSender.forwardingSenderAvailable()) {
                return PaperCommandSender.createCommandSender(hook::sendMessage);
            }
            return new PaperCommandSender(consoleSender, hook);
        }
        return new BukkitSenderProvider(consoleSender, hook);
    }

    public interface CmdCallback {
        void onMessage(String message);
    }

    public CommandSender getSender() {
        return sender;
    }
}
