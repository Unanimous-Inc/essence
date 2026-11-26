package dev.essence.core.signs;

import dev.essence.core.ChargeException;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;

public class SignDisposal extends EssenceSign {
    public SignDisposal() {
        super("Disposal");
    }

    @Override
    protected boolean onSignCreate(final ISign sign, final User player, final String username, final IEssence ess) throws SignException, ChargeException {
        if (!player.isAuthorized("essence.signs.disposal.name")) {
            sign.setLine(1, "");
            sign.setLine(2, "");
            sign.setLine(3, "");
        }
        return true;
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) {
        final String customTitle = (sign.getLine(1) + " " + sign.getLine(2) + " " + sign.getLine(3)).trim();
        final String title = customTitle.isEmpty() ? ess.getAdventureFacet().miniToLegacy(player.playerTl("disposal")) : customTitle;
        player.getBase().openInventory(ess.getServer().createInventory(player.getBase(), 36, title));
        return true;
    }
}
