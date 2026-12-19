package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public class Commandignore extends EssenceCommand {
    public Commandignore() {
        super("ignore");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            final StringBuilder sb = new StringBuilder();
            for (final UUID uuid : user._getIgnoredPlayers()) {
                final User curUser = ess.getUser(uuid);
                if (curUser != null && curUser.getName() != null && !curUser.getName().trim().isEmpty()) {
                    sb.append(curUser.getName()).append(" ");
                }
            }
            final String ignoredList = sb.toString().trim();
            user.sendTl(ignoredList.length() > 0 ? "ignoredList" : "noIgnored", ignoredList);
            return;
        }

        final User player = getPlayer(server, args, 0, false, true);

        if (player.isIgnoreExempt()) {
            user.sendTl("ignoreExempt");
        } else if (user.isIgnoredPlayer(player)) {
            storeIgnore(user, player, false);
            user.sendTl("unignorePlayer", player.getName());
        } else if (user.getUUID().equals(player.getUUID())) {
            user.sendTl("ignoreYourself");
        } else {
            storeIgnore(user, player, true);
            user.sendTl("ignorePlayer", player.getName());
        }
    }

    /**
     * Writes the ignore before the command says anything about it, and answers a write the file refused as the refusal
     * it is: an ignore that exists only in memory silences nobody at the next start, and an un-ignore that exists only
     * in memory silences the player again.
     */
    private void storeIgnore(final User user, final User target, final boolean set) throws TranslatableException {
        try {
            user.setIgnoredPlayer(target, set);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(user);
        } else {
            return Collections.emptyList();
        }
    }
}
