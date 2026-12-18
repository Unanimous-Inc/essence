package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Kit;
import dev.essence.legacy.api.TranslatableException;
import com.google.common.collect.Lists;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commanddelkit extends EssenceCommand {
    public Commanddelkit() {
        super("delkit");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            final String kitList = ess.getKits().listKits(ess, null);
            sender.sendTl(kitList.length() > 0 ? "kits" : "noKits", kitList);
            throw new NoChargeException();
        } else {
            final String kitName = ess.getKits().matchKit(args[0]);
            final Kit kit = new Kit(kitName, ess);

            if (sender.getPlayer() != null) {
                kit.checkPerms(ess.getUser(sender.getPlayer()));
            }

            try {
                if (!ess.getKits().removeKitIfPresent(kitName)) {
                    throw new TranslatableException("kitNotFound");
                }
            } catch (final IllegalStateException refused) {
                // The kit is still in kits.yml, so it is still claimable: "Deleted kit" over a kit the next start
                // restores leaves the builder believing in a change that did not happen.
                ess.getLogger().log(java.util.logging.Level.WARNING, "Could not remove kit '" + kitName
                        + "' from kits.yml, so it was not deleted: " + refused.getMessage(), refused);
                throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
            }
            sender.sendTl("deleteKit", kitName);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return Lists.newArrayList(ess.getKits().getKitKeys());
        }
        return Collections.emptyList();
    }
}
