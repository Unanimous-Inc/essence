package dev.essence.core.channels;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.utils.DurationFormat;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.util.Iterator;
import java.util.UUID;

/**
 * Formats and guards a chat line according to the channel its sender is speaking in.
 */
public final class ChannelChatListener implements Listener {

    private final Essence ess;

    public ChannelChatListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerChat(final AsyncPlayerChatEvent event) {
        if (event.isCancelled() || !this.ess.getModules().isEnabled(CoreModule.CHANNELS)) {
            return;
        }
        final Player player = event.getPlayer();
        final User user = this.ess.getUser(player);
        final UUID uuid = user.getUUID();
        final Channels channels = this.ess.getChannels();
        final Channel channel = channels.selectedChannel(uuid);
        if (channel == null) {
            return;
        }
        if (!channel.getPermission().isEmpty() && !user.isAuthorized(channel.getPermission())) {
            user.sendTl("noPerm", channel.getPermission());
            event.setCancelled(true);
            return;
        }
        final long now = System.currentTimeMillis();
        final long remaining = channels.remainingCooldown(uuid, channel, now);
        if (remaining > 0L) {
            user.sendTl("channelCooldown", DurationFormat.format(remaining));
            event.setCancelled(true);
            return;
        }
        if (channels.repeatsWords(uuid, event.getMessage(), channel, now)) {
            user.sendTl("channelRepeat");
            event.setCancelled(true);
            return;
        }
        if (channel.isLocal()) {
            final Iterator<Player> recipients = event.getRecipients().iterator();
            while (recipients.hasNext()) {
                if (!recipients.next().getWorld().equals(player.getWorld())) {
                    recipients.remove();
                }
            }
        }
        if (!channel.getFormat().isEmpty()) {
            String format = FormatUtil.replaceFormat(channel.getFormat());
            format = format.replace("{CHANNEL}", channel.getId())
                    .replace("{GROUP}", user.getGroup())
                    .replace("{WORLD}", this.ess.getSettings().getWorldAlias(player.getWorld().getName()))
                    .replace("{DISPLAYNAME}", "%1$s")
                    .replace("{MESSAGE}", "%2$s");
            event.setFormat(format.replace("%", "%%").replace("%%1$s", "%1$s").replace("%%2$s", "%2$s"));
        }
        channels.record(uuid, event.getMessage(), now);
    }
}
