package dev.essence.core.xmpp;

import dev.essence.core.IEssence;
import dev.essence.core.User;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.List;

// Routing probe: this file is inside EssenceXMPP/, so CI should run only that
// project's build and skip the :Essence suite.
class EssenceXMPPPlayerListener implements Listener {
    private final transient IEssence ess;

    EssenceXMPPPlayerListener(final IEssence ess) {
        super();
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(final PlayerJoinEvent event) {
        final User user = ess.getUser(event.getPlayer());

        Bukkit.getScheduler().scheduleSyncDelayedTask(ess, EssenceXMPP::updatePresence);

        sendMessageToSpyUsers("Player " + user.getDisplayName() + " joined the game");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChat(final AsyncPlayerChatEvent event) {
        final User user = ess.getUser(event.getPlayer());
        sendMessageToSpyUsers(String.format(event.getFormat(), user.getDisplayName(), event.getMessage()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(final PlayerQuitEvent event) {
        final User user = ess.getUser(event.getPlayer());

        Bukkit.getScheduler().scheduleSyncDelayedTask(ess, EssenceXMPP::updatePresence);

        sendMessageToSpyUsers("Player " + user.getDisplayName() + " left the game");
    }

    private void sendMessageToSpyUsers(final String message) {
        // One task, so the copies of one event go out together and the answers come back to one place: this used to
        // schedule one send per address and throw the answer away, so a server whose XMPP link is down lost every
        // join, quit and chat copy with nothing in the log while /xmppspy still looked enabled. The spy operator has no
        // reply to read, so the loss is reported the way the player-message path reports its own.
        Bukkit.getScheduler().scheduleSyncDelayedTask(ess, () -> {
            final List<String> unreached = new ArrayList<>();
            try {
                final List<String> users = EssenceXMPP.getInstance().getSpyUsers();
                synchronized (users) {
                    for (final String address : users) {
                        // Per address, not per loop: a transport that throws for one spy must not end the copies after
                        // it, and the address it threw for is a copy that did not arrive like any other.
                        try {
                            if (!EssenceXMPP.getInstance().sendMessage(address, message)) {
                                unreached.add(address);
                            }
                        } catch (final Exception dropped) {
                            unreached.add(address);
                        }
                    }
                }
            } catch (final Exception noList) {
                // getSpyUsers() itself failed: no address was attempted, so there is none to name.
            }
            EssenceXMPP.reportUnreachedCopies("the line \"" + message + "\"", unreached);
        });
    }
}
