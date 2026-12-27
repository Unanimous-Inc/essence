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
package dev.essence.core.crates;

import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * One crate being opened: the reel spins for the configured number of ticks, then the rolled reward is shown, handed
 * over and the window closes after the configured delay.
 *
 * <p>The key was consumed before this starts. If the module is switched off while the reel is spinning, the opening is
 * cancelled and the key given back instead of the roll finishing with the module disabled.</p>
 */
final class CrateOpening {

    private final Essence ess;
    private final Crates crates;
    private final Player player;
    private final CrateDefinition crate;
    private final LootEntry reward;
    private final CrateGui gui;
    private final int ticks;
    private int frame;
    private BukkitTask rollTask;
    private BukkitTask closeTask;
    private boolean finished;
    private boolean cancelled;

    CrateOpening(final Essence ess, final Crates crates, final Player player, final CrateDefinition crate,
            final LootEntry reward) {
        this.ess = ess;
        this.crates = crates;
        this.player = player;
        this.crate = crate;
        this.reward = reward;
        this.gui = CrateGui.opening(crate);
        this.ticks = Math.max(1, crates.animationTicks());
    }

    void start() {
        this.gui.renderOpeningFrame(this.crate, 0);
        this.player.openInventory(this.gui.getInventory());
        this.rollTask = Bukkit.getScheduler().runTaskTimer(this.ess, this::tick, 1L, 1L);
    }

    private void tick() {
        if (!this.ess.getModules().isEnabled(CoreModule.CRATES)) {
            cancelAndRefund();
            return;
        }
        this.frame++;
        if (this.frame >= this.ticks) {
            finish();
            return;
        }
        this.gui.renderOpeningFrame(this.crate, this.frame);
    }

    private void finish() {
        if (this.finished || this.cancelled) {
            return;
        }
        this.finished = true;
        stopRollTask();
        this.gui.renderOpeningReward(this.reward);
        this.crates.forget(this.player.getUniqueId());
        this.crates.grant(this.player, this.crate, this.reward);
        final int delay = this.crates.closeDelayTicks();
        if (delay <= 0) {
            closeIfOpen();
            return;
        }
        this.closeTask = Bukkit.getScheduler().runTaskLater(this.ess, this::closeIfOpen, delay);
    }

    void cancelAndRefund() {
        if (this.finished || this.cancelled) {
            return;
        }
        this.cancelled = true;
        stopRollTask();
        if (this.closeTask != null) {
            this.closeTask.cancel();
            this.closeTask = null;
        }
        closeIfOpen();
        this.crates.forget(this.player.getUniqueId());
        this.crates.refundKey(this.player, this.crate);
    }

    private void stopRollTask() {
        if (this.rollTask != null) {
            this.rollTask.cancel();
            this.rollTask = null;
        }
    }

    private void closeIfOpen() {
        if (this.player.getOpenInventory().getTopInventory().getHolder() instanceof CrateGui) {
            this.player.closeInventory();
        }
    }
}
