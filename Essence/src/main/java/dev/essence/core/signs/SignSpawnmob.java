package dev.essence.core.signs;

import dev.essence.core.ChargeException;
import dev.essence.core.Mob;
import dev.essence.core.SpawnMob;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;

import java.util.List;

public class SignSpawnmob extends EssenceSign {
    public SignSpawnmob() {
        super("Spawnmob");
    }

    @Override
    protected boolean onSignCreate(final ISign sign, final User player, final String username, final IEssence ess) throws SignException, ChargeException {
        validateInteger(sign, 1);
        validateTrade(sign, 3, ess);
        // Mob.fromName answers null for a name no mob table holds, so a sign for a mob that does not exist was
        // accepted here and only the first click found out, inside SpawnMob and with a message about something
        // else. The same check the click relies on refuses the sign while it is being written.
        final String mobLine = sign.getLine(2).trim();
        if (mobLine.isEmpty()) {
            throw new SignException("invalidMob");
        }
        for (final String part : SpawnMob.mobParts(mobLine)) {
            final int dataAt = part.indexOf(':');
            final String mobName = dataAt < 0 ? part : part.substring(0, dataAt);
            if (Mob.fromName(mobName) == null) {
                throw new SignException("invalidMob");
            }
        }
        return true;
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) throws SignException, ChargeException {
        final Trade charge = getTrade(sign, 3, ess);
        charge.isAffordableFor(player);

        try {
            final List<String> mobParts = SpawnMob.mobParts(sign.getLine(2));
            final List<String> mobData = SpawnMob.mobData(sign.getLine(2));
            SpawnMob.spawnmob(ess, ess.getServer(), player.getSource(), player, mobParts, mobData, Integer.parseInt(sign.getLine(1)));
        } catch (final Exception ex) {
            throw new SignException(ex, "errorWithMessage", ex.getMessage());
        }

        charge.charge(player);
        Trade.log("Sign", "Spawnmob", "Interact", username, null, username, charge, sign.getBlock().getLocation(), player.getMoney(), ess);
        return true;
    }
}
