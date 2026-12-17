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
package dev.essence.core.config.validation;

import dev.essence.core.config.ConfigProblem;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks one warp file, {@code warps/<name>.yml}.
 *
 * <p>{@code Warps.loadWarp} keeps a file only when it has a {@code name} and a {@code world}, and drops the rest with
 * nothing in the log: the warp stops existing and every {@code /warp} for it answers "no such warp" while the file is
 * still sitting in the folder. What it does keep it reads through {@link dev.essence.core.config.entities.LazyLocation},
 * whose {@code x}, {@code y} and {@code z} default to zero, so a warp with no coordinates moves the player to the
 * origin of its world rather than refusing.</p>
 */
public final class WarpsValidator extends ConfigValidator {

    /**
     * A validator over one warp file.
     *
     * @param file the warp file as it should appear in every problem, e.g. {@code warps/farm.yml}
     */
    public WarpsValidator(final String file) {
        super(file);
    }

    /**
     * Validates every {@code .yml} file directly inside a {@code warps} folder, one problem list per file.
     *
     * @param warpsFolder the folder the server reads warps from
     * @return the problems of every warp file, naming each file they come from
     */
    public static List<ConfigProblem> validateFolder(final Path warpsFolder) {
        final List<ConfigProblem> problems = new ArrayList<>();
        final List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(warpsFolder, "*.yml")) {
            for (final Path entry : entries) {
                if (Files.isRegularFile(entry)) {
                    files.add(entry);
                }
            }
        } catch (final IOException ex) {
            return problems;
        }
        files.sort(null);
        for (final Path file : files) {
            problems.addAll(new WarpsValidator("warps/" + file.getFileName()).validate(file));
        }
        return problems;
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        expectString("name", root.node("name"), "a string naming the warp");
        expectString("world", root.node("world"), "a string naming the world the warp is in");
        if (!root.node("world-name").virtual()) {
            expectString("world-name", root.node("world-name"), "a string naming the world as the server knows it");
        }
        expectNumber("x", root.node("x"), "the warp's x coordinate (a number)");
        expectNumber("y", root.node("y"), "the warp's y coordinate (a number)");
        expectNumber("z", root.node("z"), "the warp's z coordinate (a number)");
        if (!root.node("yaw").virtual()) {
            expectNumber("yaw", root.node("yaw"), "the direction the player faces (a number of degrees)");
        }
        if (!root.node("pitch").virtual()) {
            expectNumber("pitch", root.node("pitch"), "the angle the player looks up or down (a number of degrees)");
        }
        if (!root.node("lastowner").virtual()) {
            expectString("lastowner", root.node("lastowner"), "a string holding the owner's UUID");
        }
    }
}
