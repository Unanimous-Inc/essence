package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.craftbukkit.BanLookup;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.CommonPlaceholders;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Location;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.UUID;

public class Commandseen extends EssenceCommand {
    public Commandseen() {
        super("seen");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length != 1) {
            // A word past the player name used to be dropped in silence while the whole seen report printed, so the
            // sender believed the line they typed had been read whole.
            throw new NotEnoughArgumentsException();
        }
        final boolean showBan = sender.isAuthorized("essence.seen.banreason");
        final boolean showIp = sender.isAuthorized("essence.seen.ip");
        final boolean showLocation = sender.isAuthorized("essence.seen.location");
        final boolean showWhitelist = sender.isAuthorized("essence.seen.whitelist");
        final boolean searchAccounts = commandLabel.contains("alts") && sender.isAuthorized("essence.seen.alts");

        User player;
        // Check by uuid, if it fails check by name.
        try {
            final UUID uuid = UUID.fromString(args[0]);
            player = ess.getUser(uuid);
        } catch (final IllegalArgumentException ignored) { // Thrown if invalid UUID from string, check by name.
            player = ess.getOfflineUser(args[0]);
        }

        if (player == null) {
            if (!searchAccounts) {
                if (sender.isAuthorized("essence.seen.ipsearch") && FormatUtil.validIP(args[0])) {
                    if (ess.getServer().getBanList(BanList.Type.IP).isBanned(args[0])) {
                        sender.sendTl("isIpBanned", args[0]);
                    }
                    seenIP(sender, args[0], args[0]);
                    return;
                } else if (ess.getServer().getBanList(BanList.Type.IP).isBanned(args[0])) {
                    sender.sendTl("isIpBanned", args[0]);
                    return;
                } else if (BanLookup.isBanned(ess, args[0])) {
                    sender.sendTl("whoisBanned", showBan ? BanLookup.getBanEntry(ess, args[0]).getReason() : sender.tl("true"));
                    return;
                }
            }
            ess.getScheduler().runTaskAsynchronously(ess, new Runnable() {
                @Override
                public void run() {
                    final User userFromBukkit = ess.getUsers().getUser(args[0]);
                    final User found;
                    try {
                        found = userFromBukkit != null ? userFromBukkit : getPlayer(server, sender, args, 0);
                    } catch (final PlayerNotFoundException e) {
                        reportRefusal(new TranslatableException("playerNeverOnServer", args[0]));
                        return;
                    } catch (final Exception e) {
                        reportRefusal(e);
                        return;
                    }
                    // The profile sets the player's display name and sends every row of it to a connection, so it is
                    // one task on the primary thread: the nick and the reply that names it have to land together.
                    sendOnPrimaryThread(() -> showSeenMessage(sender, found, searchAccounts, showBan, showIp,
                            showLocation, showWhitelist));
                }

                private void reportRefusal(final Exception failure) {
                    sendOnPrimaryThread(() -> ess.showError(sender, failure, commandLabel));
                }
            });
        } else {
            showSeenMessage(sender, player, searchAccounts, showBan, showIp, showLocation, showWhitelist);
        }
    }

    private void showSeenMessage(final CommandSource sender, final User player, final boolean searchAccounts, final boolean showBan, final boolean showIp, final boolean showLocation, final boolean showWhitelist) {
        if (searchAccounts) {
            seenIP(sender, player.getLastLoginAddress(), player.getDisplayName());
        } else if (player.getBase().isOnline() && canInteractWith(sender, player)) {
            seenOnline(sender, player, showIp);
        } else {
            seenOffline(sender, player, showBan, showIp, showLocation, showWhitelist);
        }
    }

    private void seenOnline(final CommandSource sender, final User user, final boolean showIp) {

        user.setDisplayNick();
        sender.sendTl("seenOnline", user.getDisplayName(), DateUtil.formatDateDiff(user.getLastLogin()));

        final List<String> history = user.getPastUsernames();
        if (history != null && !history.isEmpty()) {
            sender.sendTl("seenAccounts", StringUtil.joinListSkip(", ", user.getName(), history));
        }

        if (sender.isAuthorized("essence.seen.uuid")) {
            sender.sendTl("whoisUuid", user.getBase().getUniqueId().toString());
        }

        if (sender.isAuthorized("essence.seen.firstlogin")) {
            sender.sendTl("whoisFirstLogin", DateUtil.formatDate(user.getBase().getFirstPlayed(), ess));
        }

        if (user.isAfk()) {
            sender.sendTl("whoisAFK", CommonPlaceholders.trueFalse(sender, true));
        }
        if (user.isJailed()) {
            sender.sendTl("whoisJail", user.getJailTimeout() > 0 ? user.getFormattedJailTime() : CommonPlaceholders.trueFalse(sender, true));
        }
        if (user.isMuted()) {
            final long muteTimeout = user.getMuteTimeout();
            if (!user.hasMuteReason()) {
                sender.sendTl("whoisMuted", muteTimeout > 0 ? DateUtil.formatDateDiff(muteTimeout) : CommonPlaceholders.trueFalse(sender, true));
            } else {
                sender.sendTl("whoisMutedReason", muteTimeout > 0 ? DateUtil.formatDateDiff(muteTimeout) : CommonPlaceholders.trueFalse(sender, true), user.getMuteReason());
            }
        }
        final String location = user.getGeoLocation();
        if (location != null && (!sender.isPlayer() || ess.getUser(sender.getPlayer()).isAuthorized("essence.geoip.show"))) {
            sender.sendTl("whoisGeoLocation", location);
        }
        if (showIp) {
            sender.sendTl("whoisIPAddress", user.getBase().getAddress().getAddress().toString());
        }
    }

    private void seenOffline(final CommandSource sender, final User user, final boolean showBan, final boolean showIp, final boolean showLocation, final boolean showWhitelist) {
        user.setDisplayNick();
        if (user.getLastLogout() > 0) {
            sender.sendTl("seenOffline", user.getName(), DateUtil.formatDateDiff(user.getLastLogout()));
            final List<String> history = user.getPastUsernames();
            if (history != null && history.size() > 1) {
                sender.sendTl("seenAccounts", StringUtil.joinListSkip(", ", user.getName(), history));
            }

            if (sender.isAuthorized("essence.seen.uuid")) {
                sender.sendTl("whoisUuid", user.getBase().getUniqueId());
            }
        } else {
            sender.sendTl("userUnknown", user.getName());
        }

        if (showWhitelist) {
            sender.sendTl("whoisWhitelist", CommonPlaceholders.trueFalse(sender, user.getBase().isWhitelisted()));
        }

        if (BanLookup.isBanned(ess, user)) {
            final BanEntry banEntry = BanLookup.getBanEntry(ess, user.getName());
            final Object reason = showBan ? banEntry.getReason() : CommonPlaceholders.trueFalse(sender, true);
            sender.sendTl("whoisBanned", reason);
            if (banEntry.getExpiration() != null) {
                final Date expiry = banEntry.getExpiration();
                Object expireString = AdventureUtil.parsed(sender.tl("now"));
                if (expiry.after(new Date())) {
                    expireString = DateUtil.formatDateDiff(expiry.getTime());
                }
                sender.sendTl("whoisTempBanned", expireString);
            }
        }

        if (user.isMuted()) {
            final long muteTimeout = user.getMuteTimeout();
            if (!user.hasMuteReason()) {
                sender.sendTl("whoisMuted", muteTimeout > 0 ? DateUtil.formatDateDiff(muteTimeout) : CommonPlaceholders.trueFalse(sender, true));
            } else {
                sender.sendTl("whoisMutedReason", muteTimeout > 0 ? DateUtil.formatDateDiff(muteTimeout) : CommonPlaceholders.trueFalse(sender, true), user.getMuteReason());
            }
        }

        final String location = user.getGeoLocation();
        if (location != null && (!sender.isPlayer() || ess.getUser(sender.getPlayer()).isAuthorized("essence.geoip.show"))) {
            sender.sendTl("whoisGeoLocation", location);
        }
        if (showIp) {
            if (!user.getLastLoginAddress().isEmpty()) {
                sender.sendTl("whoisIPAddress", user.getLastLoginAddress());
            }
        }
        if (showLocation) {
            final Location loc = user.getLogoutLocation();
            if (loc != null) {
                sender.sendTl("whoisLocation", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
            }
        }
    }

    private void seenIP(final CommandSource sender, final String ipAddress, final String display) {
        sender.sendTl("runningPlayerMatch", AdventureUtil.parsed(ess.getAdventureFacet().legacyToMini(display)));

        ess.runTaskAsynchronously(() -> {
            final List<String> matches = new ArrayList<>();
            for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                final User user = ess.getUsers().loadUncachedUser(u);
                if (user == null) {
                    continue;
                }

                final String uIPAddress = user.getLastLoginAddress();

                if (!uIPAddress.isEmpty() && uIPAddress.equalsIgnoreCase(ipAddress)) {
                    matches.add(user.getName());
                }
            }

            // The walk is the only part that needs this thread; a reply is written to the sender's connection, which
            // belongs to the primary one, exactly as the profile path above sends its reply.
            if (matches.size() > 0) {
                sendOnPrimaryThread(() -> {
                    sender.sendTl("matchingIPAddress");
                    sender.sendTl("matchingAccounts", StringUtil.joinList(matches));
                });
            } else {
                sendOnPrimaryThread(() -> sender.sendTl("noMatchingPlayers"));
            }

        });

    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
