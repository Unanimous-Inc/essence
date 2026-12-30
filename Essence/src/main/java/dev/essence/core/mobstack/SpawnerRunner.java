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
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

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
    private final SpawnerRules rules;
    private final Random random = new Random();
    private final Map<String, Long> lastSpawn = new HashMap<>();
    private final Map<String, Map<UUID, Location>> held = new HashMap<>();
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
        this.rules = new SpawnerRules(ess);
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
        if (!this.rules.allows(center)) {
            return;
        }
        this.hold(entry, center);
        final Long last = this.lastSpawn.get(entry.getKey());
        final int interval = this.rules.effectiveInterval(entry.getInterval(), entry.getStack(), entry.getTier());
        if (last != null && now < last + interval * 50L) {
            return;
        }
        final int limit = this.rules.capacity(entry.getTier());
        final int alive = this.aliveAround(entry, center);
        if (limit > 0 && alive >= limit) {
            return;
        }
        int toSpawn = this.rules.count();
        if (limit > 0) {
            toSpawn = Math.min(toSpawn, limit - alive);
        }
        for (int index = 0; index < toSpawn; index++) {
            final Entity spawned = world.spawnEntity(this.spawnPoint(center, this.rules.radius()), entry.getType());
            if (spawned != null) {
                SpawnerDrops.tag(spawned);
                if (entry.getTier() > 0) {
                    spawned.getPersistentDataContainer().set(SpawnerBlockListener.TIER_KEY,
                            PersistentDataType.INTEGER, entry.getTier());
                }
            }
            if (spawned != null && this.rules.contained()) {
                this.held.computeIfAbsent(entry.getKey(), ignored -> new LinkedHashMap<>())
                        .put(spawned.getUniqueId(), center.clone());
            }
        }
        this.lastSpawn.put(entry.getKey(), now);
    }

    private int aliveAround(final SpawnerEntry entry, final Location center) {
        final double range = Math.max(1.0D, this.rules.radius());
        int alive = 0;
        for (final Entity entity : center.getWorld().getNearbyEntities(center, range, range, range)) {
            if (entity.getType() == entry.getType()) {
                alive++;
            }
        }
        return alive;
    }

    private Location spawnPoint(final Location center, final double radius) {
        if (radius <= 0.0D) {
            return center.clone();
        }
        final double angle = this.random.nextDouble() * Math.PI * 2.0D;
        final double distance = radius * Math.sqrt(this.random.nextDouble());
        return center.clone().add(Math.cos(angle) * distance, 0.0D, Math.sin(angle) * distance);
    }

    private void hold(final SpawnerEntry entry, final Location center) {
        final Map<UUID, Location> tracked = this.held.get(entry.getKey());
        if (tracked == null || tracked.isEmpty()) {
            return;
        }
        final double radius = this.rules.radius();
        for (final UUID id : new java.util.ArrayList<>(tracked.keySet())) {
            final Entity entity = Bukkit.getEntity(id);
            if (entity == null || !entity.isValid()) {
                tracked.remove(id);
                continue;
            }
            if (!this.rules.contained() || entity.getLocation().distanceSquared(center) > radius * radius) {
                entity.teleport(center);
            }
        }
    }
}
