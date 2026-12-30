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
package dev.essence.core.anticheat;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.modules.CoreModule;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * The anti-cheat module's state: the hook registry, the freeze flag and the title a frozen player is shown.
 *
 * <p>The freeze flag lives on the user so the core move listener and the module's listener agree on it. Turning the
 * module off clears every freeze and stops the repeating title task, so a module switched off leaves nobody stuck in
 * place.</p>
 */
public final class Anticheat {

    public static final int DEFAULT_REPEAT_SECONDS = 3;
    public static final String DEFAULT_FREEZE_TITLE = "&cYou are frozen";
    public static final String DEFAULT_FREEZE_SUBTITLE = "&7Do not move while staff review your case";

    private final Essence ess;
    private final AntiCheatHooks hooks;
    private volatile boolean active;
    private transient BukkitTask titleTask;
    private transient int titleTaskSeconds;

    /**
     * Creates the service and detects the anti-cheat plugins once at enable.
     *
     * @param ess the plugin
     */
    public Anticheat(final Essence ess) {
        this.ess = ess;
        this.hooks = new AntiCheatHooks(ess);
        this.hooks.refresh();
    }

    /** The hook registry. */
    public AntiCheatHooks getHooks() {
        return this.hooks;
    }

    /**
     * Freezes or unfreezes a player, showing or clearing the freeze title.
     *
     * @param target the player whose state changes
     * @param frozen true to freeze, false to release
     */
    public void setFrozen(final User target, final boolean frozen) {
        if (target == null) {
            return;
        }
        target.setFreeze(frozen);
        if (frozen) {
            showFreezeTitle(target);
        } else {
            target.getBase().resetTitle();
        }
    }

    /**
     * Shows the configured freeze title to a frozen player.
     *
     * @param target the frozen player
     */
    public void showFreezeTitle(final User target) {
        if (target == null || target.getBase() == null) {
            return;
        }
        final String title = colorize(freezeTitle());
        final String subtitle = colorize(freezeSubtitle());
        target.getBase().sendTitle(title, subtitle, 10, 70, 20);
    }

    /** How many online players are frozen right now. */
    public int frozenCount() {
        int count = 0;
        for (final User user : this.ess.getOnlineUsers()) {
            if (user.isFreeze()) {
                count++;
            }
        }
        return count;
    }

    /** How many online players are vanished right now. */
    public int vanishedCount() {
        int count = 0;
        for (final User user : this.ess.getOnlineUsers()) {
            if (user.isVanished()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Starts or stops the title task when the module is switched on or off.
     *
     * <p>Turning the module off clears every freeze flag as well as stopping the task, so a player frozen before the
     * switch moved is free to move afterwards.</p>
     *
     * @param enabled whether the anticheat module is on
     */
    public void setTaskActive(final boolean enabled) {
        if (this.active == enabled) {
            if (enabled) {
                this.hooks.refresh();
                restartTaskIfIntervalChanged();
            }
            return;
        }
        this.active = enabled;
        if (enabled) {
            this.hooks.refresh();
            startTask();
        } else {
            stopTask();
            clearFreezes();
        }
    }

    /** Whether the module is currently active. */
    public boolean isActive() {
        return this.active;
    }

    /** Opens the staff screen listing the online players for a viewer. */
    public void openStaff(final Player viewer, final int page) {
        viewer.openInventory(AnticheatStaffMenu.list(this.ess, viewer, page).getInventory());
    }

    /** The configured freeze title. */
    public String freezeTitle() {
        return config().getString("anticheat.freeze.title", DEFAULT_FREEZE_TITLE);
    }

    /** The configured freeze subtitle. */
    public String freezeSubtitle() {
        return config().getString("anticheat.freeze.subtitle", DEFAULT_FREEZE_SUBTITLE);
    }

    /** Seconds between repeated freeze titles; 0 shows the title only once. */
    public int freezeRepeatSeconds() {
        return Math.max(0, config().getInt("anticheat.freeze.repeat-seconds", DEFAULT_REPEAT_SECONDS));
    }

    /** Whether vanished players are listed on the staff screen to holders of {@code essence.vanish.see}. */
    public boolean vanishVisibleInStaffScreen() {
        return config().getBoolean("anticheat.vanish.show-in-staff-screen", true);
    }

    private void restartTaskIfIntervalChanged() {
        final int seconds = freezeRepeatSeconds();
        if (this.titleTask != null && this.titleTaskSeconds == seconds) {
            return;
        }
        stopTask();
        if (seconds > 0) {
            startTask();
        }
    }

    private void startTask() {
        final int seconds = freezeRepeatSeconds();
        if (seconds <= 0 || this.titleTask != null) {
            return;
        }
        final long ticks = seconds * 20L;
        this.titleTaskSeconds = seconds;
        this.titleTask = this.ess.getServer().getScheduler().runTaskTimer(this.ess, new Runnable() {
            @Override
            public void run() {
                if (!Anticheat.this.active || !Anticheat.this.ess.getModules().isEnabled(CoreModule.ANTICHEAT)) {
                    return;
                }
                for (final User user : Anticheat.this.ess.getOnlineUsers()) {
                    if (user.isFreeze()) {
                        Anticheat.this.showFreezeTitle(user);
                    }
                }
            }
        }, ticks, ticks);
    }

    private void stopTask() {
        if (this.titleTask != null) {
            this.titleTask.cancel();
            this.titleTask = null;
        }
        this.titleTaskSeconds = 0;
    }

    private void clearFreezes() {
        for (final User user : this.ess.getOnlineUsers()) {
            if (user.isFreeze()) {
                user.setFreeze(false);
                if (user.getBase() != null) {
                    user.getBase().resetTitle();
                }
            }
        }
    }

    private static String colorize(final String text) {
        return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }
}
