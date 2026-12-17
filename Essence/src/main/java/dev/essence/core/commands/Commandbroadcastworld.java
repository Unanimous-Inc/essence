package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.FormatUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.World;

import java.util.Collections;
import java.util.List;

public class Commandbroadcastworld extends EssenceCommand {

    public Commandbroadcastworld() {
        super("broadcastworld");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        World world = user.getWorld();
        String message = getFinalArg(args, 0);
        if (ess.getSettings().isAllowWorldInBroadcastworld()) {
            final World argWorld = ess.getWorld(args[0]);
            if (argWorld == null) {
                // The setting says the first word names a world, so a word that names none is a typo. Sending
                // the broadcast to the sender's own world with the typo in the message is the one answer they
                // cannot tell from the one they asked for.
                throw new NotEnoughArgumentsException();
            }
            world = argWorld;
            message = getFinalArg(args, 1);
        }

        sendBroadcast(world, user.getDisplayName(), message);
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        final World world = ess.getWorld(args[0]);
        if (world == null) {
            throw new TranslatableException("invalidWorld");
        }
        sendBroadcast(world, sender.getSender().getName(), getFinalArg(args, 1));
    }

    private void sendBroadcast(final World world, final String name, final String message) throws Exception {
        if (message.isEmpty()) {
            throw new NotEnoughArgumentsException();
        }
        final String formatted = FormatUtil.replaceFormat(message).replace("\\n", "\n");
        ess.broadcastTl(null, u -> !u.getBase().getWorld().equals(world), true, "broadcast",
                AdventureUtil.parsed(
                        ess.getAdventureFacet().legacyToMiniWithUrls(ess.getAdventureFacet().escapeTags(formatted))),
                AdventureUtil.parsed(ess.getAdventureFacet().legacyToMini(name)));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1 && (!sender.isPlayer() || ess.getSettings().isAllowWorldInBroadcastworld())) {
            final List<String> worlds = Lists.newArrayList();
            for (final World world : server.getWorlds()) {
                worlds.add(world.getName());
            }
            return worlds;
        } else {
            return Collections.emptyList();
        }
    }
}
