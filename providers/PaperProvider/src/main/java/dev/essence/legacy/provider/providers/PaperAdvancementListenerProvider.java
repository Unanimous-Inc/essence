package dev.essence.legacy.provider.providers;

import io.papermc.paper.advancement.AdvancementDisplay;
import io.papermc.paper.text.PaperComponents;
import dev.essence.legacy.provider.AbstractAchievementEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.serializer.ComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.metadata.MetadataValue;

public class PaperAdvancementListenerProvider implements Listener {
    private final ComponentSerializer<Component, TextComponent, String> serializer;

    public PaperAdvancementListenerProvider() {
        this.serializer = plainTextSerializer();
    }

    private static ComponentSerializer<Component, TextComponent, String> plainTextSerializer() {
        try {
            return PaperComponents.plainTextSerializer();
        } catch (final NoSuchMethodError e) {
            // Paper 1.16.5-1.18.0, both on our supported-server list, only ship the deprecated
            // plainSerializer() name, which the modern compile API no longer declares.
            return reflectivePlainSerializer(e);
        }
    }

    private static ComponentSerializer<Component, TextComponent, String> reflectivePlainSerializer(final NoSuchMethodError original) {
        try {
            return (ComponentSerializer<Component, TextComponent, String>) PaperComponents.class.getMethod("plainSerializer").invoke(null);
        } catch (final ReflectiveOperationException e) {
            // Re-throw the original failure so the caller's unsupported-version warning still fires.
            throw original;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAdvancement(final PlayerAdvancementDoneEvent event) {
        final AdvancementDisplay display = event.getAdvancement().getDisplay();
        if (display != null && display.doesAnnounceToChat()) {
            if (isVanished(event)) {
                event.message(null);
                return;
            }
            Bukkit.getPluginManager().callEvent(new AbstractAchievementEvent(event.getPlayer(), serializer.serialize(display.title())));
        }
    }

    // Provider modules don't depend on Essence core, so we check vanish via Bukkit metadata
    // rather than casting to IUser. Essence sets this in User.setVanished().
    private boolean isVanished(final PlayerAdvancementDoneEvent event) {
        for (final MetadataValue val : event.getPlayer().getMetadata("vanished")) {
            if (val.asBoolean()) {
                return true;
            }
        }
        return false;
    }
}
