package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.DamageEventProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;

@SuppressWarnings("UnstableApiUsage")
@ProviderData(description = "1.20.4+ Damage Event Provider", weight = 1)
public class ModernDamageEventProvider implements DamageEventProvider {
    private final DamageSource MAGIC_SOURCE = DamageSource.builder(DamageType.MAGIC).build();

    @Override
    public EntityDamageEvent callDamageEvent(Player player, EntityDamageEvent.DamageCause cause, double damage) {
        final EntityDamageEvent ede = new EntityDamageEvent(player, cause, MAGIC_SOURCE, damage);
        player.getServer().getPluginManager().callEvent(ede);
        return ede;
    }

    @ProviderTest
    public static boolean test() {
        try {
            Class.forName("org.bukkit.damage.DamageSource");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }
}
