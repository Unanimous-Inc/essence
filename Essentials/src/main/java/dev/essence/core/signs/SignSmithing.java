package dev.essence.core.signs;

import dev.essence.core.User;
import dev.essence.legacy.api.IEssentials;
import dev.essence.legacy.provider.ContainerProvider;

public class SignSmithing extends EssentialsSign {
    public SignSmithing() {
        super("Smithing");
    }

    @Override
    protected boolean onSignCreate(final ISign sign, final User player, final String username, final IEssentials ess) {
        if (ess.provider(ContainerProvider.class) == null) {
            player.sendTl("unsupportedBrand");
            return false;
        }
        return true;
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssentials ess) {
        ess.provider(ContainerProvider.class).openSmithingTable(player.getBase());
        return true;
    }
}
