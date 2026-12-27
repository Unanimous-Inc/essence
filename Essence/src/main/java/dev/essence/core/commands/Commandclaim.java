/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.EconomyGuard;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.claims.Claim;
import dev.essence.core.claims.ClaimListener;
import dev.essence.core.claims.Claims;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.Server;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** Claims land, manages the trust list and flags, and lists claims for sale or buys them. */
public class Commandclaim extends EssenceCommand {

    private static final String BASE_NODE = "essence.claim";
    private static final String ADMIN_NODE = "essence.claim.admin";
    private static final List<String> ACTIONS = Arrays.asList(
            "wand", "create", "delete", "info", "list", "trust", "untrust", "flag", "sell", "buy");

    public Commandclaim() {
        super("claim");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args)
            throws Exception {
        if (!sender.isAuthorized(BASE_NODE)) {
            throw new TranslatableException("noPerm", BASE_NODE);
        }
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        final Claims claims = ((Essence) this.ess).getClaims();
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        switch (action) {
            case "wand":
                giveWand(sender);
                return;
            case "create":
                create(sender, claims, args);
                return;
            case "delete":
                delete(sender, claims, args);
                return;
            case "info":
                info(sender, claims, args);
                return;
            case "list":
                list(sender, claims);
                return;
            case "trust":
                trust(server, sender, claims, args);
                return;
            case "untrust":
                untrust(server, sender, claims, args);
                return;
            case "flag":
                flag(sender, claims, args);
                return;
            case "sell":
                sell(sender, claims, args);
                return;
            case "buy":
                buy(sender, claims, args);
                return;
            default:
                throw new NotEnoughArgumentsException();
        }
    }

    private void giveWand(final CommandSource sender) throws TranslatableException {
        final Player player = requirePlayer(sender);
        player.getInventory().addItem(ClaimListener.wand());
        sender.sendTl("claimWandGiven");
    }

    private void create(final CommandSource sender, final Claims claims, final String[] args) throws Exception {
        final Player player = requirePlayer(sender);
        final User user = this.ess.getUser(player);
        final String name = args.length >= 2 ? args[1].toLowerCase(Locale.ENGLISH)
                : claims.suggestedName(player.getUniqueId());
        final Claims.Selection selection = claims.selection(player.getUniqueId());
        if (selection == null || !selection.isComplete()) {
            throw new TranslatableException("claimNoSelection");
        }
        final Claims.Selection checked;
        try {
            checked = claims.validate(name, selection.getFirst(), selection.getSecond());
        } catch (final Claims.ClaimException refused) {
            throw translate(refused);
        }
        final long blocks = checked.blocks();
        final BigDecimal cost = claims.creationCost(blocks);
        if (cost.signum() > 0) {
            EconomyGuard.requireEnabled(this.ess);
            if (!user.canAfford(cost)) {
                throw new TranslatableException("claimNotEnoughMoney", display(cost));
            }
        }
        final Claim claim;
        try {
            claim = claims.create(name, player.getUniqueId(), player.getName(), selection.getFirst(),
                    selection.getSecond());
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("claimWriteRefused", refused.getMessage());
        }
        if (cost.signum() > 0) {
            try {
                user.takeMoney(cost, null, UserBalanceUpdateEvent.Cause.SPECIAL);
            } catch (final RuntimeException failed) {
                rollbackCreate(sender, claims, claim, player.getName(), failed);
                return;
            }
        }
        claims.clearSelection(player.getUniqueId());
        sender.sendTl("claimCreated", claim.getName(), String.valueOf(claim.blocks()), display(cost));
    }

    private void rollbackCreate(final CommandSource sender, final Claims claims, final Claim claim,
            final String playerName, final RuntimeException failed) {
        this.ess.getLogger().log(Level.WARNING, "the claim '" + claim.getName() + "' for " + playerName
                + " could not be charged, so the claim was removed: " + failed.getMessage(), failed);
        try {
            claims.remove(claim.getName());
        } catch (final Claims.ClaimException | RuntimeException refused) {
            this.ess.getLogger().log(Level.SEVERE, "claims.yml refused to remove '" + claim.getName()
                    + "' after an unpaid claim: " + refused.getMessage(), refused);
        }
        sender.sendTl("claimCreateFailed");
    }

    private void delete(final CommandSource sender, final Claims claims, final String[] args) throws Exception {
        final Player player = requirePlayer(sender);
        final Claim claim = resolve(sender, claims, args.length >= 2 ? args[1] : null, player);
        requireOwner(sender, player, claim);
        try {
            claims.remove(claim.getName());
        } catch (final Claims.ClaimException refused) {
            throw translate(refused);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("claimWriteRefused", refused.getMessage());
        }
        sender.sendTl("claimDeleted", claim.getName());
    }

    private void info(final CommandSource sender, final Claims claims, final String[] args) throws Exception {
        final Player player = sender.isPlayer() ? sender.getPlayer() : null;
        final Claim claim = resolve(sender, claims, args.length >= 2 ? args[1] : null, player);
        sender.sendTl("claimInfoHeader", claim.getName(), claim.getOwnerName().isEmpty() ? claim.getOwner().toString()
                : claim.getOwnerName());
        sender.sendTl("claimInfoArea", String.valueOf(claim.blocks()), claim.getMinX() + ", " + claim.getMinY() + ", "
                + claim.getMinZ(), claim.getMaxX() + ", " + claim.getMaxY() + ", " + claim.getMaxZ(), claim.getWorld());
        sender.sendTl("claimInfoFlags", yesNo(claim.isBuildProtected()), yesNo(claim.isContainerProtected()),
                yesNo(claim.isPvpAllowed()));
        final List<String> trusted = new ArrayList<>();
        for (final Claim.Trust entry : claim.getTrusted().values()) {
            trusted.add(entry.getName() + " (" + String.join(", ", entry.getPermissions()) + ")");
        }
        sender.sendTl("claimInfoTrusted", trusted.isEmpty() ? "nobody" : String.join(", ", trusted));
        if (claim.isForSale()) {
            sender.sendTl("claimInfoSale", display(claim.getForSale()));
        } else {
            sender.sendTl("claimInfoNotForSale");
        }
    }

    private void list(final CommandSource sender, final Claims claims) throws Exception {
        final Player player = requirePlayer(sender);
        final List<Claim> owned = claims.ownedBy(player.getUniqueId());
        if (owned.isEmpty()) {
            sender.sendTl("claimListEmpty");
            return;
        }
        sender.sendTl("claimListHeader", String.valueOf(owned.size()));
        for (final Claim claim : owned) {
            sender.sendTl("claimListEntry", claim.getName(), String.valueOf(claim.blocks()),
                    claim.isForSale() ? display(claim.getForSale()) : "-");
        }
    }

    private void trust(final Server server, final CommandSource sender, final Claims claims, final String[] args)
            throws Exception {
        final Player player = requirePlayer(sender);
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final Claim claim = requireOwnedAtLocation(sender, claims, player);
        final User target = getPlayer(server, sender, args, 1);
        final Set<String> permissions = new LinkedHashSet<>();
        if (args.length == 2) {
            permissions.addAll(Claim.ALL_PERMISSIONS);
        } else {
            for (int i = 2; i < args.length; i++) {
                final String permission = args[i].toLowerCase(Locale.ENGLISH);
                if (!Claim.ALL_PERMISSIONS.contains(permission)) {
                    throw new TranslatableException("claimTrustUnknown", args[i]);
                }
                permissions.add(permission);
            }
        }
        try {
            claims.trust(claim.getName(), target.getBase().getUniqueId(), target.getName(), permissions);
        } catch (final Claims.ClaimException refused) {
            throw translate(refused);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("claimWriteRefused", refused.getMessage());
        }
        sender.sendTl("claimTrusted", target.getName(), claim.getName(), String.join(", ", permissions));
    }

    private void untrust(final Server server, final CommandSource sender, final Claims claims, final String[] args)
            throws Exception {
        final Player player = requirePlayer(sender);
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final Claim claim = requireOwnedAtLocation(sender, claims, player);
        final User target = getPlayer(server, sender, args, 1);
        try {
            claims.untrust(claim.getName(), target.getBase().getUniqueId());
        } catch (final Claims.ClaimException refused) {
            throw translate(refused);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("claimWriteRefused", refused.getMessage());
        }
        sender.sendTl("claimUntrusted", target.getName(), claim.getName());
    }

    private void flag(final CommandSource sender, final Claims claims, final String[] args) throws Exception {
        final Player player = requirePlayer(sender);
        if (args.length < 3) {
            throw new NotEnoughArgumentsException();
        }
        final Claim claim = requireOwnedAtLocation(sender, claims, player);
        final String flagName = args[1].toLowerCase(Locale.ENGLISH);
        final String raw = args[2].toLowerCase(Locale.ENGLISH);
        final boolean value;
        if ("true".equals(raw) || "on".equals(raw)) {
            value = true;
        } else if ("false".equals(raw) || "off".equals(raw)) {
            value = false;
        } else {
            throw new TranslatableException("claimBadFlagValue", args[2]);
        }
        try {
            claims.setFlag(claim.getName(), flagName, value);
        } catch (final Claims.ClaimException refused) {
            throw translate(refused);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("claimWriteRefused", refused.getMessage());
        }
        sender.sendTl("claimFlagSet", flagName, yesNo(value), claim.getName());
    }

    private void sell(final CommandSource sender, final Claims claims, final String[] args) throws Exception {
        final Player player = requirePlayer(sender);
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final Claim claim = requireOwnedAtLocation(sender, claims, player);
        if ("cancel".equalsIgnoreCase(args[1])) {
            try {
                claims.cancelSale(claim.getName());
            } catch (final Claims.ClaimException refused) {
                throw translate(refused);
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("claimWriteRefused", refused.getMessage());
            }
            sender.sendTl("claimSaleCancelled", claim.getName());
            return;
        }
        final BigDecimal price;
        try {
            price = new BigDecimal(args[1].trim());
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("claimBadPrice", args[1]);
        }
        if (price.signum() <= 0) {
            throw new TranslatableException("claimBadPrice", args[1]);
        }
        try {
            claims.sell(claim.getName(), price);
        } catch (final Claims.ClaimException refused) {
            throw translate(refused);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("claimWriteRefused", refused.getMessage());
        }
        sender.sendTl("claimListedForSale", claim.getName(), display(price.stripTrailingZeros()));
    }

    private void buy(final CommandSource sender, final Claims claims, final String[] args) throws Exception {
        final Player player = requirePlayer(sender);
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final Claim claim = claims.get(args[1]);
        if (claim == null) {
            throw new TranslatableException("claimNotFound", args[1]);
        }
        if (!claim.isForSale()) {
            throw new TranslatableException("claimNotForSale", claim.getName());
        }
        if (claim.isOwner(player.getUniqueId())) {
            throw new TranslatableException("claimOwnClaim", claim.getName());
        }
        EconomyGuard.requireEnabled(this.ess);
        final BigDecimal price = claim.getForSale();
        final User buyer = this.ess.getUser(player);
        if (!buyer.canAfford(price)) {
            throw new TranslatableException("claimNotEnoughMoney", display(price));
        }
        final UUID sellerId = claim.getOwner();
        final String sellerName = claim.getOwnerName();
        try {
            claims.transfer(claim.getName(), player.getUniqueId(), player.getName());
        } catch (final Claims.ClaimException refused) {
            throw translate(refused);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("claimWriteRefused", refused.getMessage());
        }
        final User seller = this.ess.getUser(sellerId);
        try {
            buyer.payUser(seller, price, UserBalanceUpdateEvent.Cause.COMMAND_SELL);
        } catch (final Exception failed) {
            try {
                claims.transfer(claim.getName(), sellerId, sellerName);
            } catch (final Claims.ClaimException | RuntimeException refused) {
                this.ess.getLogger().log(Level.SEVERE, "claims.yml refused to put '" + claim.getName()
                        + "' back to " + sellerName + " after a refused payment: " + refused.getMessage(), refused);
            }
            throw new TranslatableException("claimBuyFailed", claim.getName());
        }
        buyer.sendTl("claimBought", claim.getName(), display(price.stripTrailingZeros()), sellerName);
        if (seller.getBase().isOnline()) {
            seller.sendTl("claimSold", claim.getName(), display(price.stripTrailingZeros()), player.getName());
        }
    }

    private Claim requireOwnedAtLocation(final CommandSource sender, final Claims claims, final Player player)
            throws TranslatableException {
        final Claim claim = claims.at(player.getLocation());
        if (claim == null) {
            throw new TranslatableException("claimNotHere");
        }
        requireOwner(sender, player, claim);
        return claim;
    }

    private void requireOwner(final CommandSource sender, final Player player, final Claim claim)
            throws TranslatableException {
        if (!claim.isOwner(player.getUniqueId()) && !sender.isAuthorized(ADMIN_NODE)) {
            throw new TranslatableException("claimNotYours", claim.getName());
        }
    }

    private Claim resolve(final CommandSource sender, final Claims claims, final String name, final Player player)
            throws TranslatableException {
        final Claim claim;
        if (name != null) {
            claim = claims.get(name);
        } else if (player != null) {
            claim = claims.at(player.getLocation());
        } else {
            claim = null;
        }
        if (claim == null) {
            throw new TranslatableException("claimNotFound", name == null ? "here" : name);
        }
        return claim;
    }

    private Player requirePlayer(final CommandSource sender) throws TranslatableException {
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        return sender.getPlayer();
    }

    private static TranslatableException translate(final Claims.ClaimException refused) {
        return new TranslatableException(refused.getKey(), refused.getArgs());
    }

    private String display(final BigDecimal amount) {
        return NumberUtil.displayCurrency(amount, this.ess);
    }

    private static String yesNo(final boolean value) {
        return value ? "on" : "off";
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel,
            final String[] args) {
        if (args.length == 1) {
            return ACTIONS;
        }
        if (args.length == 2) {
            final String action = args[0].toLowerCase(Locale.ENGLISH);
            if ("create".equals(action) || "delete".equals(action) || "info".equals(action)) {
                final Claims claims = ((Essence) this.ess).getClaims();
                return claims == null ? new ArrayList<String>() : new ArrayList<>(claims.all().keySet());
            }
            if ("trust".equals(action) || "untrust".equals(action)) {
                return getPlayers(sender);
            }
            if ("flag".equals(action)) {
                return Arrays.asList("build", "containers", "pvp");
            }
        }
        if (args.length == 3 && "flag".equalsIgnoreCase(args[0])) {
            return Arrays.asList("true", "false");
        }
        return Collections.emptyList();
    }
}
