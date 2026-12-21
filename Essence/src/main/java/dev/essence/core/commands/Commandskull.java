package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.utils.EnumUtil;
import dev.essence.core.utils.MaterialUtil;
import com.google.common.collect.Lists;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerProfile;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

public class Commandskull extends EssenceCommand {

    private static final Pattern NAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]+$");
    private static final Pattern URL_VALUE_PATTERN = Pattern.compile("^[0-9a-fA-F]{64}$");
    private static final Pattern BASE_64_PATTERN = Pattern.compile("^[A-Za-z0-9+/=]{180}$");

    private static final Material SKULL_ITEM = EnumUtil.getMaterial("PLAYER_HEAD", "SKULL_ITEM");

    private final boolean playerProfileSupported;

    public Commandskull() {
        super("skull");

        // The player profile API is only available in newer versions of Spigot 1.18.1 and above
        boolean playerProfileSupported = true;
        try {
            Class.forName("org.bukkit.profile.PlayerProfile");
        } catch (final ClassNotFoundException e) {
            playerProfileSupported = false;
        }
        this.playerProfileSupported = playerProfileSupported;
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final String owner;
        final User player;
        if (args.length == 2) {
            player = getPlayer(server, args, 1, false, false);
        } else {
            player = user;
        }

        // The node that says "you may name an owner other than yourself" belongs to whoever typed the command, not to
        // the player who is handed the head: asked of the receiver, a player without the node minted any name's skull
        // by naming a receiver who holds it, and a staffer who holds it got their own head whenever the receiver did
        // not. The tab-complete below already asks the sender, so this half now agrees with it.
        if (args.length > 0 && user.isAuthorized("essence.skull.others")) {
            if (BASE_64_PATTERN.matcher(args[0]).matches()) {
                try {
                    final String decoded = new String(Base64.getDecoder().decode(args[0]));
                    final JsonObject jsonObject = JsonParser.parseString(decoded).getAsJsonObject();
                    final String url = jsonObject
                            .getAsJsonObject("textures")
                            .getAsJsonObject("SKIN")
                            .get("url")
                            .getAsString();
                    owner = url.substring(url.lastIndexOf("/") + 1);
                } catch (final Exception e) {
                    // Any exception that can realistically happen here is caused by an invalid texture value
                    throw new TranslatableException("skullInvalidBase64");
                }

                if (!URL_VALUE_PATTERN.matcher(owner).matches()) {
                    throw new TranslatableException("skullInvalidBase64");
                }
            } else if (!NAME_PATTERN.matcher(args[0]).matches()) {
                throw new TranslatableException("alphaNames");
            } else {
                owner = args[0];
            }
        } else {
            owner = user.getName();
        }

        ItemStack itemSkull = user.getItemInHand();
        final SkullMeta metaSkull;
        boolean spawn = false;

        if (itemSkull != null && MaterialUtil.isPlayerHead(itemSkull) && user == player) {
            metaSkull = (SkullMeta) itemSkull.getItemMeta();
        } else if (user == player ? user.isAuthorized("essence.skull.spawn") : user.isAuthorized("essence.skull.spawn.others")) {
            itemSkull = new ItemStack(SKULL_ITEM, 1, (byte) 3);
            metaSkull = (SkullMeta) itemSkull.getItemMeta();
            spawn = true;
        } else {
            throw new TranslatableException("invalidSkull");
        }

        if (metaSkull.hasOwner() && !user.isAuthorized("essence.skull.modify")) {
            throw new TranslatableException("noPermissionSkull");
        }

        editSkull(user, player, itemSkull, metaSkull, owner, spawn);
    }

    private void editSkull(final User user, final User receive, final ItemStack stack, final SkullMeta skullMeta, final String owner, final boolean spawn) {
        ess.runTaskAsynchronously(() -> {
            // Run this stuff async because it causes an HTTP request. Nothing in this block may touch the item meta:
            // item meta belongs to the server thread that owns the item, and a write from this one is a race on a live
            // server and what threw ConcurrentModificationException out of the suite.

            final PlayerProfile resolvedProfile;
            final boolean ownerByName;
            final boolean resolveOwningPlayer;

            final String shortOwnerName;
            if (URL_VALUE_PATTERN.matcher(owner).matches()) {
                if (!playerProfileSupported) {
                    user.sendTl("unsupportedFeature");
                    return;
                }

                final URL url;
                try {
                    url = new URL("https://textures.minecraft.net/texture/" + owner);
                } catch (final MalformedURLException e) {
                    // The URL should never be malformed
                    throw new RuntimeException(e);
                }

                final PlayerProfile profile = ess.getServer().createPlayerProfile(UUID.randomUUID());
                profile.getTextures().setSkin(url);
                resolvedProfile = profile;
                ownerByName = false;
                resolveOwningPlayer = false;

                shortOwnerName = owner.substring(0, 7);
            } else {
                if (playerProfileSupported) {
                    PlayerProfile profile = null;
                    boolean byName = false;
                    boolean owningPlayer = false;
                    try {
                        profile = ess.getServer().createPlayerProfile(null, owner);
                        profile = profile.update().join();
                        owningPlayer = true;
                    } catch (final Exception e) {
                        byName = true;
                    }
                    resolvedProfile = profile;
                    ownerByName = byName;
                    resolveOwningPlayer = owningPlayer;
                } else {
                    resolvedProfile = null;
                    ownerByName = true;
                    resolveOwningPlayer = false;
                }

                shortOwnerName = owner;
            }

            final String shortNameFinal = shortOwnerName;

            ess.scheduleSyncDelayedTask(() -> {
                // The profile was fetched on the worker; every write it implies belongs here, on the thread that owns
                // the item.
                if (ownerByName) {
                    //noinspection deprecation
                    skullMeta.setOwner(owner);
                } else if (resolvedProfile != null) {
                    skullMeta.setOwnerProfile(resolvedProfile);
                }
                if (resolveOwningPlayer && skullMeta.getOwnerProfile() == null) {
                    final OfflinePlayer offline = ess.getServer().getOfflinePlayer(owner);
                    skullMeta.setOwningPlayer(offline);
                }
                skullMeta.setDisplayName("§fSkull of " + shortNameFinal);
                stack.setItemMeta(skullMeta);
                if (spawn) {
                    Inventories.addItem(receive.getBase(), stack);
                    receive.sendTl("givenSkull", shortNameFinal);
                    if (user != receive) {
                        user.sendTl("givenSkullOther", receive.getDisplayName(), shortNameFinal);
                    }
                    return;
                }
                user.sendTl("skullChanged", shortNameFinal);
            });
        });
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            if (user.isAuthorized("essence.skull.others")) {
                return getPlayers(user);
            } else {
                return Lists.newArrayList(user.getName());
            }
        } else if (args.length == 2){
            if (user.isAuthorized("essence.skull.others")) {
                return getPlayers(user);
            } else {
                return Lists.newArrayList(user.getName());
            }
        } else {
            return Collections.emptyList();
        }
    }

}
