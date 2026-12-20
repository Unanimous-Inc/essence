package dev.essence.core.commands;

import dev.essence.core.RandomTeleport;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.World;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

public class Commandsettpr extends EssenceCommand {
    public Commandsettpr() {
        super("settpr");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        // The first argument is the world the location is for. Writing an entry for a world this server does not
        // have is how tpr.yml gets a location that /tpr can never use, so the typo is refused here.
        if (ess.getWorld(args[0]) == null) {
            throw new TranslatableException("invalidWorld");
        }
        final RandomTeleport randomTeleport = ess.getRandomTeleport();
        if ("center".equalsIgnoreCase(args[1])) {
            store(() -> randomTeleport.setCenter(args[0], user.getLocation()));
            user.sendTl("settpr");
            return;
        }
        if (args.length < 3) {
            throw new NotEnoughArgumentsException();
        }
        final double value;
        try {
            value = Double.parseDouble(args[2]);
        } catch (final NumberFormatException ex) {
            // A range that is not a number used to surface as an internal error rather than as the
            // usage line this command answers every other bad argument with.
            throw new NotEnoughArgumentsException(ex);
        }
        if ("minrange".equalsIgnoreCase(args[1])) {
            store(() -> randomTeleport.setMinRange(args[0], value));
        } else if ("maxrange".equalsIgnoreCase(args[1])) {
            store(() -> randomTeleport.setMaxRange(args[0], value));
        } else {
            throw new NotEnoughArgumentsException();
        }
        user.sendTl("settprValue", args[1].toLowerCase(), args[2].toLowerCase());
    }

    /**
     * Answers a {@code tpr.yml} that refused the write instead of letting it out as an internal error.
     *
     * <p>The setter throws once the file has refused, and the node it put back means nothing was set, so the sentence
     * the admin reads is the store's own refusal rather than a trace.</p>
     *
     * @param write the store call whose refusal is the answer
     */
    private static void store(final Write write) throws TranslatableException {
        try {
            write.run();
        } catch (final IllegalStateException refused) {
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
    }

    /** A store call that can refuse. */
    private interface Write {
        void run() throws TranslatableException;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return user.getServer().getWorlds().stream().map(World::getName).collect(Collectors.toList());
        } else if (args.length == 2) {
            return Arrays.asList("center", "minrange", "maxrange");
        }
        return Collections.emptyList();
    }
}
