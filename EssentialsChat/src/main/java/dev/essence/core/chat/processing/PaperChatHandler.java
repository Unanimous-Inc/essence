package dev.essence.core.chat.processing;

import dev.essence.core.Essentials;
import dev.essence.core.chat.EssentialsChat;
import dev.essence.legacy.provider.AbstractChatEvent;
import dev.essence.legacy.provider.providers.PaperChatListenerProvider;
import org.bukkit.plugin.PluginManager;

public class PaperChatHandler extends AbstractChatHandler {
    public PaperChatHandler(Essentials ess, EssentialsChat essChat) {
        super(ess, essChat);
    }

    public void registerListeners() {
        final PluginManager pm = essChat.getServer().getPluginManager();
        pm.registerEvents(new ChatListener(), essChat);
    }

    public final class ChatListener extends PaperChatListenerProvider {
        @Override
        public void onChatLowest(AbstractChatEvent event) {
            handleChatFormat(event);
        }

        @Override
        public void onChatNormal(AbstractChatEvent event) {
            handleChatRecipients(event);
        }

        @Override
        public void onChatHighest(AbstractChatEvent event) {
            handleChatPostFormat(event);
            handleChatSubmit(event);
        }
    }
}
