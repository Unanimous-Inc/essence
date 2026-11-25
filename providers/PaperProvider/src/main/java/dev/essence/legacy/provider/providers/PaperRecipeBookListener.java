package dev.essence.legacy.provider.providers;

import com.destroystokyo.paper.event.player.PlayerRecipeBookClickEvent;
import dev.essence.legacy.provider.ProviderListener;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;

import java.util.function.Consumer;

public class PaperRecipeBookListener extends ProviderListener {
    public PaperRecipeBookListener(final Consumer<Event> function) {
        super(function);
    }

    @EventHandler
    public void onPlayerRecipeBookClick(final PlayerRecipeBookClickEvent event) {
        function.accept(event);
    }
}
