package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.provider.ContainerProvider;
import org.bukkit.Server;

public class Commandanvil extends EssentialsCommand {

    public Commandanvil() {
        super("anvil");
    }

    @Override
    protected void run(Server server, User user, String commandLabel, String[] args) throws Exception {
        final ContainerProvider containerProvider = ess.provider(ContainerProvider.class);

        if (containerProvider == null) {
            user.sendTl("unsupportedBrand");
            return;
        }

        containerProvider.openAnvil(user.getBase());
    }
}
