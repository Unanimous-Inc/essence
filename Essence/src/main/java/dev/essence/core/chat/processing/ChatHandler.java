package dev.essence.core.chat.processing;

import dev.essence.core.Essence;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.legacy.provider.AbstractChatEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.plugin.PluginManager;

public class ChatHandler extends AbstractChatHandler {
    public ChatHandler(Essence ess) {
        super(ess);
    }

    public void registerListeners(final PluginManager pm) {
        pm.registerEvents(new ChatLowest(), ess);
        pm.registerEvents(new ChatNormal(), ess);
        pm.registerEvents(new ChatHighest(), ess);
    }

    private AbstractChatEvent wrap(final AsyncPlayerChatEvent event) {
        return new SpigotChatEvent(event);
    }

    private final class ChatLowest implements ChatListener {
        @Override
        @EventHandler(priority = EventPriority.LOWEST)
        public void onPlayerChat(AsyncPlayerChatEvent event) {
            handleChatFormat(wrap(event));
        }
    }

    private final class ChatNormal implements ChatListener {
        @Override
        @EventHandler(priority = EventPriority.NORMAL)
        public void onPlayerChat(AsyncPlayerChatEvent event) {
            handleChatRecipients(wrap(event));
        }
    }

    private final class ChatHighest implements ChatListener {
        @Override
        @EventHandler(priority = EventPriority.HIGHEST)
        public void onPlayerChat(AsyncPlayerChatEvent event) {
            final AbstractChatEvent absEvent = wrap(event);
            handleChatPostFormat(absEvent);
            handleChatSubmit(absEvent);
            if (!absEvent.isCancelled()) {
                MetricsAccess.increment(ess, MetricsCatalog.KEY_CHAT_MESSAGES);
            }
        }
    }
}
