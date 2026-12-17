package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.core.utils.CommonPlaceholders;
import com.google.common.collect.Lists;
import org.bukkit.Server;
import org.bukkit.World;

import java.util.Collections;
import java.util.List;

public class Commandthunder extends EssenceCommand {
    public Commandthunder() {
        super("thunder");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        final World world = user.getWorld();
        final boolean setThunder = args[0].equalsIgnoreCase("true");

        if (args.length == 1) {
            world.setThundering(setThunder);
            user.sendTl("thunder", CommonPlaceholders.enableDisable(user.getSource(), setThunder));
            return;
        }

        final int duration;
        try {
            duration = Integer.parseInt(args[1]);
        } catch (final NumberFormatException ex) {
            throw new NotEnoughArgumentsException(ex);
        }

        world.setThundering(setThunder);
        world.setThunderDuration(duration * 20);
        user.sendTl("thunderDuration", CommonPlaceholders.enableDisable(user.getSource(), setThunder), duration);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return Lists.newArrayList("true", "false");
        } else if (args.length == 2) {
            return COMMON_DATE_DIFFS;
        } else {
            return Collections.emptyList();
        }
    }
}
