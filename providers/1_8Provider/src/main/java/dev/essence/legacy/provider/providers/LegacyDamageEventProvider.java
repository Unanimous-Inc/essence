package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.DamageEventProvider;
import dev.essence.providers.ProviderData;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;

@ProviderData(description = "Legacy Damage Event Provider")
public class LegacyDamageEventProvider implements DamageEventProvider {
    @Override
    public EntityDamageEvent callDamageEvent(Player player, EntityDamageEvent.DamageCause cause, double damage) {
        final EntityDamageEvent ede = new EntityDamageEvent(player, cause, damage);
        player.getServer().getPluginManager().callEvent(ede);
        return ede;
    }
}
