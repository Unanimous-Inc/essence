package dev.essence.core.signs;

import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;

public class SignWorkbench extends EssenceSign {
    public SignWorkbench() {
        super("Workbench");
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) {
        player.getBase().openWorkbench(null, true);
        return true;
    }
}
