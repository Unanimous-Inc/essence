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
package dev.essence.core.death;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.utils.DurationFormat;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

/**
 * Applies the death module settings: keep permissions, corpse storage and temporary death bans.
 */
public final class DeathListener implements Listener {

    private final Essence ess;

    /**
     * Creates the listener for one plugin instance.
     *
     * @param ess the plugin
     */
    public DeathListener(final Essence ess) {
        this.ess = ess;
    }

    /**
     * Handles a player's death: keeps experience or inventory when permitted, stores a corpse when enabled and
     * records a temporary death ban when configured.
     *
     * @param event the death event
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onDeath(final PlayerDeathEvent event) {
        final Player player = event.getEntity();
        final User user = this.ess.getUser(player);
        final String world = player.getWorld().getName();
        if (user.isAuthorized("essence.death.keepxp") || flag("keep-xp", world, false)) {
            event.setKeepLevel(true);
            event.setDroppedExp(0);
        }
        if (user.isAuthorized("essence.death.keepinv") || flag("keep-inventory", world, false)) {
            event.setKeepInventory(true);
            event.getDrops().clear();
        }
        if (corpseEnabled(world) && !event.getDrops().isEmpty()) {
            if (this.ess.getDeaths().hasCorpse(player.getUniqueId())) {
                user.sendTl("deathCorpsePending");
            } else {
                final List<ItemStack> drops = new ArrayList<>(event.getDrops());
                try {
                    this.ess.getDeaths().storeCorpse(player.getUniqueId(), player.getLocation(), drops);
                    event.getDrops().clear();
                    user.sendTl("deathCorpseStored");
                } catch (final IllegalStateException refused) {
                    this.ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
                    user.sendTl("deathCorpseWriteRefused");
                }
            }
        }
        final int banSeconds = banSeconds(world);
        if (banSeconds > 0) {
            try {
                this.ess.getDeaths().ban(player.getUniqueId(), System.currentTimeMillis() + banSeconds * 1000L);
                user.sendTl("deathBanApplied", DurationFormat.formatSeconds(banSeconds));
            } catch (final IllegalStateException refused) {
                this.ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
        }
    }

    /**
     * Refuses a joining player while their temporary death ban is still running.
     *
     * @param event the join event
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(final PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        final Long expiry = this.ess.getDeaths().banExpiry(player.getUniqueId());
        if (expiry == null) {
            return;
        }
        final long remaining = expiry - System.currentTimeMillis();
        if (remaining <= 0L) {
            try {
                this.ess.getDeaths().unban(player.getUniqueId());
            } catch (final IllegalStateException refused) {
                this.ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
            return;
        }
        player.kickPlayer(tlLiteral("deathBanRemaining", DurationFormat.format(remaining)));
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    private boolean flag(final String path, final String world, final boolean defaultValue) {
        final EssenceConfiguration config = config();
        final boolean fallback = config.getBoolean("death." + path, defaultValue);
        return config.getBoolean("death.worlds." + world + "." + path, fallback);
    }

    private boolean corpseEnabled(final String world) {
        final EssenceConfiguration config = config();
        final boolean fallback = config.getBoolean("death.corpse.enabled", true);
        return config.getBoolean("death.worlds." + world + ".corpse.enabled", fallback);
    }

    private int banSeconds(final String world) {
        final EssenceConfiguration config = config();
        final int fallback = config.getInt("death.ban.seconds", 0);
        return Math.max(0, config.getInt("death.worlds." + world + ".ban-seconds", fallback));
    }
}
