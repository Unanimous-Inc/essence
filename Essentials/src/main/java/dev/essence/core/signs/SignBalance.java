package dev.essence.core.signs;

import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.IEssentials;

public class SignBalance extends EssentialsSign {
    public SignBalance() {
        super("Balance");
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssentials ess) throws SignException {
        player.sendTl("balance", AdventureUtil.parsed(NumberUtil.displayCurrency(player.getMoney(), ess)));
        return true;
    }
}
