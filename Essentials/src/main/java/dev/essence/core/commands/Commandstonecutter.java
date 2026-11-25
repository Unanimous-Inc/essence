package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.provider.ContainerProvider;
import org.bukkit.Server;

public class Commandstonecutter extends EssentialsCommand {

    public Commandstonecutter() {
        super("stonecutter");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final ContainerProvider containerProvider = ess.provider(ContainerProvider.class);

        if (containerProvider == null) {
            user.sendTl("unsupportedBrand");
            return;
        }

        containerProvider.openStonecutter(user.getBase());
    }
}
