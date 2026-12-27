package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.channels.Channel;
import dev.essence.core.channels.Channels;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commandchannel extends EssenceCommand {

    public Commandchannel() {
        super("channel");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final Channels channels = ((Essence) this.ess).getChannels();
        if (args.length == 0) {
            user.sendTl("channelList", StringUtil.joinList(channels.names()) + " (" + channels.getSelected(user.getUUID()) + ")");
            return;
        }
        final Channel channel = channels.get(args[0]);
        if (channel == null) {
            throw new TranslatableException("channelUnknown", args[0]);
        }
        if (!channel.getPermission().isEmpty() && !user.isAuthorized(channel.getPermission())) {
            throw new TranslatableException("noPerm", channel.getPermission());
        }
        channels.select(user.getUUID(), channel.getId());
        user.sendTl("channelSwitched", channel.getId());
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return ((Essence) this.ess).getChannels().names();
        }
        return Collections.emptyList();
    }
}
