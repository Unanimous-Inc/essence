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
package dev.essence.core.mobstack;

import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.utils.EnumUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;

/**
 * Spawns the configured mob at each registered custom spawner on its own interval.
 *
 * <p>The repeating task is handed to the scheduler once and started or cancelled by the module toggle, so a module
 * switched off stops ticking before the next restart.</p>
 */
public final class SpawnerRunner implements Runnable {

    private static final Material SPAWNER_BLOCK = EnumUtil.getMaterial("SPAWNER", "MOB_SPAWNER");

    private final Essence ess;
    private final Spawners store;
    private final Map<String, Long> lastSpawn = new HashMap<>();
    private BukkitTask task;
    private boolean active;

    /**
     * Binds the runner to the plugin and its spawner store.
     *
     * @param ess the plugin
     * @param store the spawners to spawn from
     */
    public SpawnerRunner(final Essence ess, final Spawners store) {
        this.ess = ess;
        this.store = store;
    }

    /**
     * Starts or stops the repeating task after the module toggle changed.
     *
     * @param enabled whether the module is on
     */
    public void setActive(final boolean enabled) {
        if (this.active == enabled) {
            return;
        }
        this.active = enabled;
        if (enabled) {
            startTask();
        } else {
            stopTask();
        }
    }

    /** Stops the task for plugin shutdown. */
    public void shutdown() {
        this.active = false;
        stopTask();
    }

    private void startTask() {
        if (this.task != null) {
            return;
        }
        this.task = this.ess.getServer().getScheduler().runTaskTimer(this.ess, this, 20L, 20L);
    }

    private void stopTask() {
        if (this.task != null) {
            this.task.cancel();
            this.task = null;
        }
    }

    /** Whether the module is switched on. */
    public boolean enabled() {
        return this.ess.getModules().isEnabled(CoreModule.MOBSTACK);
    }

    @Override
    public void run() {
        run(System.currentTimeMillis());
    }

    /**
     * Spawns every custom spawner whose interval has come round.
     *
     * @param now the current time in milliseconds
     */
    public void run(final long now) {
        if (!enabled()) {
            return;
        }
        for (final SpawnerEntry entry : this.store.all()) {
            tick(entry, now);
        }
    }

    private void tick(final SpawnerEntry entry, final long now) {
        final Long last = this.lastSpawn.get(entry.getKey());
        if (last != null && now < last + entry.getInterval() * 50L) {
            return;
        }
        final Location center = entry.center();
        if (center == null) {
            return;
        }
        final World world = center.getWorld();
        if (world == null || !world.isChunkLoaded(entry.getX() >> 4, entry.getZ() >> 4)) {
            return;
        }
        if (world.getBlockAt(entry.getX(), entry.getY(), entry.getZ()).getType() != SPAWNER_BLOCK) {
            return;
        }
        world.spawnEntity(center, entry.getType());
        this.lastSpawn.put(entry.getKey(), now);
    }
}
