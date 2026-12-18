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
        final Boolean stated = onOrOff(args[0]);

        if (stated == null) {
            // A first word that is neither true nor false is a duration: "/thunder 300" asks for thunder for five
            // minutes, and reading every word but "true" as false turned it into a command that cleared the storm the
            // sender asked for.
            if (args.length > 1) {
                throw new NotEnoughArgumentsException();
            }
            final int seconds = parseSeconds(args[0]);
            world.setThundering(true);
            world.setThunderDuration(thunderTicks(seconds));
            user.sendTl("thunderDuration", CommonPlaceholders.enableDisable(user.getSource(), true), seconds);
            return;
        }

        if (args.length == 1) {
            world.setThundering(stated);
            user.sendTl("thunder", CommonPlaceholders.enableDisable(user.getSource(), stated));
            return;
        }

        final int seconds = parseSeconds(args[1]);
        world.setThundering(stated);
        world.setThunderDuration(thunderTicks(seconds));
        user.sendTl("thunderDuration", CommonPlaceholders.enableDisable(user.getSource(), stated), seconds);
    }

    /**
     * The on/off word {@code /thunder} accepts, or null when the argument is not one of the two.
     *
     * @param arg the first argument as it was typed
     * @return true or false, or null for anything else
     */
    private static Boolean onOrOff(final String arg) {
        if ("true".equalsIgnoreCase(arg)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(arg)) {
            return Boolean.FALSE;
        }
        return null;
    }

    /**
     * The duration the sender typed, in seconds.
     *
     * @param arg the duration as it was typed
     * @return the number of seconds
     * @throws NotEnoughArgumentsException when the argument is not a count of seconds
     */
    private static int parseSeconds(final String arg) throws NotEnoughArgumentsException {
        final int seconds;
        try {
            seconds = Integer.parseInt(arg);
        } catch (final NumberFormatException ex) {
            throw new NotEnoughArgumentsException(ex);
        }
        if (seconds < 0) {
            throw new NotEnoughArgumentsException();
        }
        return seconds;
    }

    /**
     * The duration a world can hold: {@code seconds * 20}, clamped into the int range the way {@code /weather}
     * clamps the same arithmetic.
     *
     * @param seconds the duration as it was typed
     * @return the number of ticks to apply
     */
    private static int thunderTicks(final int seconds) {
        return (int) Math.min((long) seconds * 20, Integer.MAX_VALUE);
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
