package dev.essence.discord.listeners;

import dev.essence.legacy.provider.AbstractChatEvent;
import dev.essence.legacy.provider.providers.PaperChatListenerProvider;
import dev.essence.api.v2.ChatType;
import dev.essence.api.v2.events.discord.DiscordChatMessageEvent;
import dev.essence.discord.JDADiscordService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public class PaperChatListener extends PaperChatListenerProvider {
    private final JDADiscordService jda;

    public PaperChatListener(JDADiscordService jda) {
        super(false);
        this.jda = jda;
    }

    @Override
    public void onChatMonitor(AbstractChatEvent event) {
        if (event.isCancelled()) {
            return;
        }

        final Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(jda.getPlugin(), () -> {
            final DiscordChatMessageEvent chatEvent = new DiscordChatMessageEvent(event.getPlayer(), event.getMessage(), ChatType.UNKNOWN);
            chatEvent.setCancelled(!jda.getSettings().isShowAllChat() && !event.recipients().containsAll(Bukkit.getOnlinePlayers()));
            Bukkit.getPluginManager().callEvent(chatEvent);
            if (chatEvent.isCancelled()) {
                return;
            }

            jda.sendChatMessage(player, chatEvent.getMessage());
        });
    }
}
