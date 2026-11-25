package dev.essence.core.signs;

import dev.essence.core.User;
import dev.essence.legacy.api.IEssentials;

public class SignWorkbench extends EssentialsSign {
    public SignWorkbench() {
        super("Workbench");
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssentials ess) {
        player.getBase().openWorkbench(null, true);
        return true;
    }
}
