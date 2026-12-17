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
package dev.essence.core.worlds;

import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.World;
import org.bukkit.WorldCreator;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Creates, loads, unloads and retires worlds on the server's behalf.
 *
 * <p>Nothing here destroys data. Retiring a world unloads it and moves its folder under
 * {@code plugins/Essence/worlds-trash/<name>-<timestamp>/}, so a delete that was a mistake is a folder rename away
 * from being undone; if the folder cannot be moved the command fails and the folder stays exactly where it was. The
 * refusals - the default world, a world players are standing in, a world other files still point at - are the
 * command's to decide and this class's to carry out, so the reasoning lives in one place and the wording in another.
 */
public final class WorldLifecycle {
    /** Where a retired world's folder goes, inside the plugin's data folder. */
    public static final String TRASH_FOLDER = "worlds-trash";

    private final transient IEssence ess;
    /** How a world is made; the production one is a {@link WorldCreator}, and a test substitutes a recorder. */
    private final transient WorldFactory factory;

    public WorldLifecycle(final IEssence ess) {
        this(ess, WorldFactory::withWorldCreator);
    }

    public WorldLifecycle(final IEssence ess, final WorldFactory factory) {
        this.ess = ess;
        this.factory = factory;
    }

    /**
     * Creates a world.
     *
     * @param name the world's name
     * @param type the kind of world to create
     * @param seed the seed to create it with, or null to let the server pick one
     * @return the world, loaded
     * @throws TranslatableException when a world of that name is loaded or already has a folder
     */
    public World create(final String name, final World.Environment type, final Long seed)
            throws TranslatableException {
        if (this.ess.getServer().getWorld(name) != null) {
            throw new TranslatableException("worldAlreadyLoaded", name);
        }
        if (this.folderOf(name).isDirectory()) {
            throw new TranslatableException("worldFolderExists", name);
        }
        final World created;
        try {
            created = this.factory.create(name, type, seed);
        } catch (final RuntimeException failed) {
            // A factory that throws is still "the server would not make this world", and the operator is owed the name
            // of the world rather than a stack trace with no context.
            throw new TranslatableException(failed, "worldCreateFailed", name);
        }
        if (created == null) {
            throw new TranslatableException("worldCreateFailed", name);
        }
        return created;
    }

    /**
     * Loads a world that has a folder on disk.
     *
     * @param name the world's name
     * @return the world, loaded
     * @throws TranslatableException when it is already loaded or has no folder
     */
    public World load(final String name) throws TranslatableException {
        final World loaded = this.ess.getServer().getWorld(name);
        if (loaded != null) {
            throw new TranslatableException("worldAlreadyLoaded", name);
        }
        if (!this.folderOf(name).isDirectory()) {
            throw new TranslatableException("worldLoadFailed", name);
        }
        final World world = new WorldCreator(name).createWorld();
        if (world == null) {
            throw new TranslatableException("worldLoadFailed", name);
        }
        return world;
    }

    /**
     * Unloads a world, saving it first.
     *
     * @param world the world to unload
     * @throws TranslatableException when the server refuses
     */
    public void unload(final World world) throws TranslatableException {
        if (!this.ess.getServer().unloadWorld(world, true)) {
            throw new TranslatableException("worldUnloadFailed", world.getName());
        }
    }

    /**
     * Moves an unloaded world's folder into the trash folder.
     *
     * @param name the world's name
     * @param source the folder the world was loaded from, which must already be unloaded
     * @return the folder the world was moved to
     * @throws TranslatableException when the folder cannot be moved, in which case it is left where it was
     */
    public File retire(final String name, final File source) throws TranslatableException {
        final File trash = new File(this.ess.getDataFolder(), TRASH_FOLDER);
        if (!trash.isDirectory() && !trash.mkdirs() && !trash.isDirectory()) {
            throw new TranslatableException("worldDeleteMoveFailed", source.toString(), trash.toString());
        }
        final File target = new File(trash, name + '-' + System.currentTimeMillis());
        try {
            Files.move(source.toPath(), target.toPath());
        } catch (final IOException failed) {
            // Never a delete as a fallback: the operator is told where the folder still is and can move it by hand.
            throw new TranslatableException("worldDeleteMoveFailed", source.toString(), target.toString());
        }
        return target;
    }

    /**
     * @param name a world name
     * @return the folder the server would load that world from, whether or not it exists
     */
    private File folderOf(final String name) {
        return new File(this.ess.getServer().getWorldContainer(), name);
    }
}
