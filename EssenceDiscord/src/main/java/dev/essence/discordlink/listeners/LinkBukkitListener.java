package dev.essence.discordlink.listeners;

import dev.essence.core.utils.FormatUtil;
import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import dev.essence.api.v2.events.UserMailEvent;
import dev.essence.api.v2.events.discord.DiscordMessageEvent;
import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.api.v2.services.discord.MessageType;
import dev.essence.discord.util.MessageUtil;
import dev.essence.discordlink.DiscordLinkSettings;
import dev.essence.discordlink.DiscordLink;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import dev.essence.core.User;

import java.util.UUID;

import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class LinkBukkitListener implements Listener {
    private final DiscordLink ess;

    public LinkBukkitListener(DiscordLink ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMail(final UserMailEvent event) {
        if (!ess.getSettings().isRelayMail()) {
            return;
        }

        final String discordId = ess.getLinkManager().getDiscordId(event.getRecipient().getBase().getUniqueId());
        if (discordId == null) {
            return;
        }

        final String sanitizedName = MessageUtil.sanitizeDiscordMarkdown(event.getMessage().getSenderUsername());
        final String sanitizedMessage = MessageUtil.sanitizeDiscordMarkdown(FormatUtil.stripFormat(event.getMessage().getMessage()));

        ess.getApi().getMemberById(discordId).whenComplete((member, error) -> {
            // A member the guild does not have is not a fault: there is nobody to send to. A lookup that failed is,
            // and it has to say so — the sender's mail vanished with nothing in the log to show for it.
            if (error != null) {
                ess.getLogger().log(Level.WARNING, "Could not relay mail to the Discord account " + discordId
                        + " linked to " + event.getRecipient().getBase().getUniqueId()
                        + ": the member lookup failed", error);
                return;
            }
            if (member == null) {
                return;
            }
            final String recipientName = event.getRecipient().getBase().getName();
            final UUID senderId = event.getMessage().getSenderUUID();
            member.sendPrivateMessage(tlLiteral("discordMailLine", sanitizedName, sanitizedMessage))
                    .thenAccept(delivered -> {
                        if (delivered) {
                            return;
                        }
                        // The mail row is written by MailServiceImpl#sendMail right after this event returns, so by the
                        // time a private message has failed the mail itself is in the mailbox: what did not arrive is
                        // the notification. The sender is the one who has to know that, and the operator wants the name
                        // and the reason in the log.
                        ess.getLogger().log(Level.WARNING, "The mail from " + event.getMessage().getSenderUsername()
                                + " to " + recipientName + " could not be announced on Discord: the private message"
                                + " was not delivered, the mail is waiting in the mailbox");
                        if (senderId == null) {
                            return;
                        }
                        ess.getEss().scheduleSyncDelayedTask(() -> {
                            final User sender = ess.getEss().getUser(senderId);
                            if (sender == null || sender.getBase() == null || !sender.getBase().isOnline()) {
                                return;
                            }
                            sender.sendTl("mailDiscordNoticeFailed", recipientName);
                        });
                    });
        });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onConnect(final AsyncPlayerPreLoginEvent event) {
        if (ess.getSettings().getLinkPolicy() != DiscordLinkSettings.LinkPolicy.KICK) {
            return;
        }

        if (!ess.getLinkManager().isLinked(event.getUniqueId())) {
            String code;
            try {
                code = ess.getLinkManager().createCode(event.getUniqueId());
            } catch (IllegalArgumentException e) {
                code = e.getMessage();
            }
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, ess.getEss().getAdventureFacet().miniToLegacy(tlLiteral("discordLinkLoginKick", "/link " + code, ess.getApi().getInviteUrl())));
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(final PlayerInteractEvent event) {
        if (ess.getSettings().getLinkPolicy() != DiscordLinkSettings.LinkPolicy.FREEZE) {
            return;
        }

        if (!ess.getLinkManager().isLinked(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onCommand(final PlayerCommandPreprocessEvent event) {
        if (ess.getSettings().getLinkPolicy() != DiscordLinkSettings.LinkPolicy.FREEZE) {
            return;
        }

        //todo maybe allowed commands
        if (!ess.getLinkManager().isLinked(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            String code;
            try {
                code = ess.getLinkManager().createCode(event.getPlayer().getUniqueId());
            } catch (IllegalArgumentException e) {
                code = e.getMessage();
            }
            ess.getEss().getUser(event.getPlayer()).sendTl("discordLinkLoginPrompt", "/link " + code, ess.getApi().getInviteUrl());
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(final AsyncPlayerChatEvent event) {
        if (ess.getSettings().getLinkPolicy() != DiscordLinkSettings.LinkPolicy.FREEZE) {
            return;
        }

        if (!ess.getLinkManager().isLinked(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            String code;
            try {
                code = ess.getLinkManager().createCode(event.getPlayer().getUniqueId());
            } catch (IllegalArgumentException e) {
                code = e.getMessage();
            }
            ess.getEss().getUser(event.getPlayer()).sendTl("discordLinkLoginPrompt", "/link " + code, ess.getApi().getInviteUrl());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUserDataLoad(final AsyncUserDataLoadEvent event) {
        if (ess.getSettings().getLinkPolicy() != DiscordLinkSettings.LinkPolicy.FREEZE) {
            return;
        }

        if (!ess.getLinkManager().isLinked(event.getUser().getBase().getUniqueId())) {
            event.getUser().setFreeze(true);
            String code;
            try {
                code = ess.getLinkManager().createCode(event.getUser().getBase().getUniqueId());
            } catch (IllegalArgumentException e) {
                code = e.getMessage();
            }
            event.getUser().sendTl("discordLinkLoginPrompt", "/link " + code, ess.getApi().getInviteUrl());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDiscordMessage(final DiscordMessageEvent event) {
        if (ess.getSettings().isBlockUnlinkedChat() && event.getType() == MessageType.DefaultTypes.CHAT && !ess.getLinkManager().isLinked(event.getUUID())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onUserLinkStatusChange(final DiscordLinkStatusChangeEvent event) {
        if (event.isLinked() || ess.getSettings().getLinkPolicy() == DiscordLinkSettings.LinkPolicy.NONE) {
            if (event.getUser() != null) {
                event.getUser().setFreeze(false);
            }
            return;
        }

        if (event.getUser() == null || !event.getUser().getBase().isOnline()) {
            return;
        }

        String code;
        try {
            code = ess.getLinkManager().createCode(event.getUser().getBase().getUniqueId());
        } catch (IllegalArgumentException e) {
            code = e.getMessage();
        }
        final String finalCode = code;

        switch (ess.getSettings().getLinkPolicy()) {
            case KICK: {
                final Runnable kickTask = () -> event.getUser().getBase().kickPlayer(ess.getEss().getAdventureFacet().miniToLegacy(event.getUser().playerTl("discordLinkLoginKick", "/link " + finalCode, ess.getApi().getInviteUrl())));
                if (Bukkit.isPrimaryThread()) {
                    kickTask.run();
                } else {
                    ess.getEss().scheduleSyncDelayedTask(kickTask);
                }
                break;
            }
            case FREEZE: {
                event.getUser().sendTl("discordLinkLoginPrompt", "/link " + code, ess.getApi().getInviteUrl());
                event.getUser().setFreeze(true);
                break;
            }
            default: {
                throw new IllegalStateException();
            }
        }
    }
}
