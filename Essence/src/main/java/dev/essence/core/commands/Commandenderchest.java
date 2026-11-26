package dev.essence.core.commands;

import dev.essence.core.User;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commandenderchest extends EssenceCommand {
    public Commandenderchest() {
        super("enderchest");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        User target = user;
        if (args.length > 0 && user.isAuthorized("essence.enderchest.others")) {
            target = getPlayer(server, user, args, 0);
        }

        user.getBase().closeInventory();
        user.getBase().openInventory(target.getBase().getEnderChest());
        user.setEnderSee(!target.equals(user));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1 && user.isAuthorized("essence.enderchest.others")) {
            return getPlayers(user);
        } else {
            return Collections.emptyList();
        }
    }
}
