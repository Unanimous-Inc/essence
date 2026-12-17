package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.World;

import java.util.Collections;
import java.util.List;

public class Commandweather extends EssenceCommand {
    public Commandweather() {
        super("weather");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final boolean isStorm;
        if (args.length == 0) {
            if (commandLabel.endsWith("sun")) {
                isStorm = false;
            } else if (commandLabel.endsWith("storm") || commandLabel.endsWith("rain")) {
                isStorm = true;
            } else {
                throw new NotEnoughArgumentsException();
            }
        } else {
            isStorm = args[0].equalsIgnoreCase("storm");
        }

        final World world = user.getWorld();

        if (args.length > 1) {
            final int ticks = parseDuration(args[1]);
            world.setStorm(isStorm);
            world.setWeatherDuration(ticks);
            user.sendTl(isStorm ? "weatherStormFor" : "weatherSunFor", world.getName(), String.valueOf(ticks / 20));
            return;
        }
        world.setStorm(isStorm);
        user.sendTl(isStorm ? "weatherStorm" : "weatherSun", world.getName());
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) { //running from console means inserting a world arg before other args
            throw new NotEnoughArgumentsException(sender.tl("weatherConsoleUsage", commandLabel));
        }

        final boolean isStorm = args[1].equalsIgnoreCase("storm");
        final World world = server.getWorld(args[0]);
        if (world == null) {
            throw new TranslatableException("weatherInvalidWorld", args[0]);
        }

        if (args.length > 2) {
            final int ticks = parseDuration(args[2]);
            world.setStorm(isStorm);
            world.setWeatherDuration(ticks);
            sender.sendTl(isStorm ? "weatherStormFor" : "weatherSunFor", world.getName(), String.valueOf(ticks / 20));
            return;
        }
        world.setStorm(isStorm);
        sender.sendTl(isStorm ? "weatherStorm" : "weatherSun", world.getName());
    }

    /**
     * The duration the sender typed, as ticks. A duration that is not a number is the sender's mistake and
     * belongs in the command's own argument refusal, not as {@code Integer.parseInt}'s exception escaping to the
     * dispatcher, which can only recognise it as an argument failure by inspecting the cause and logs it as a
     * command error with a stack trace.
     *
     * @param arg the duration as it was typed
     * @return the number of ticks to apply
     * @throws NotEnoughArgumentsException when the argument is not a number
     */
    private static int parseDuration(final String arg) throws NotEnoughArgumentsException {
        try {
            return toTicks(Integer.parseInt(arg));
        } catch (final NumberFormatException ex) {
            throw new NotEnoughArgumentsException(ex);
        }
    }

    /**
     * The duration a world can hold: {@code seconds * 20}, clamped into the int range the way {@code /burn} clamps
     * the same arithmetic. A duration too long to honour lands at the top of the range instead of wrapping into a
     * different one, and a negative duration lands at zero instead of shortening the weather.
     *
     * @param seconds the duration as it was typed
     * @return the number of ticks to apply, never negative and never wrapped
     */
    private static int toTicks(final int seconds) {
        return (int) Math.max(0L, Math.min((long) seconds * 20, Integer.MAX_VALUE));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return Lists.newArrayList("storm", "sun");
        } else if (args.length == 2) {
            return COMMON_DURATIONS;
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> worlds = Lists.newArrayList();
            for (final World world : server.getWorlds()) {
                worlds.add(world.getName());
            }
            return worlds;
        } else if (args.length == 2) {
            return Lists.newArrayList("storm", "sun");
        } else if (args.length == 3) {
            return COMMON_DURATIONS;
        } else {
            return Collections.emptyList();
        }
    }
}
