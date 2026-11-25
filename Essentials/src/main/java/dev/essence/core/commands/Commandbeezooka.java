package dev.essence.core.commands;

import dev.essence.core.Mob;
import dev.essence.core.User;
import dev.essence.core.utils.VersionUtil;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Entity;

public class Commandbeezooka extends EssentialsCommand {

    public Commandbeezooka() {
        super("beezooka");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (VersionUtil.getServerBukkitVersion().isLowerThan(VersionUtil.v1_15_R01)) {
            user.sendTl("unsupportedFeature");
            return;
        }

        final Entity bee = Mob.BEE.spawn(user.getWorld(), server, user.getBase().getEyeLocation());
        bee.setVelocity(user.getBase().getEyeLocation().getDirection().multiply(2));

        ess.scheduleSyncDelayedTask(() -> {
            final Location loc = bee.getLocation();
            bee.remove();
            loc.getWorld().createExplosion(loc, 0F);
        }, 20);
    }

}
