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
package dev.essence.core;

import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.IEssence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that an upgrade step copes with a {@code userdata} path the process cannot list as a folder.
 *
 * <p>{@code File#listFiles()} answers {@code null}, not an empty array, when the path is not a folder or cannot be
 * read, and every upgrade step here walked the answer without asking. A start with such a path therefore died inside
 * the one-time upgrade with a {@code NullPointerException}, and the plugin never finished enabling - the server owner
 * saw a broken plugin rather than an upgrade that had nothing to do. The steps are one-shot, so nothing else ever
 * runs them: the failure is the whole feature.</p>
 *
 * <p>The markers file is pre-filled so every other step is already recorded done, which leaves the step under test
 * as the only one that runs: the case is about one null check, not about the whole upgrade. The plugin is a double
 * and no server is mocked, so no plugin load is added to the suite.</p>
 */
public class EssenceUpgradeTest {

    /** Every step {@code afterSettings} runs, except the one under test. */
    private static final String ALL_OTHER_STEPS_DONE = String.join(System.lineSeparator(),
            "updateRandomTeleport: true",
            "updateUsersMailList: true",
            "updateUsersStupidLegacyPathNames: true",
            "updatePurgeBrokenNpcAccounts: true",
            "updateUsersIgnoreListUUID: true",
            "updateUsersPowerToolsFormat: true",
            "updateUsersHomesFormat: true",
            "deleteOldItemsCsv: true",
            "updateSpawnsToNewSpawnsConfig: true",
            "updateJailsToNewJailsConfig: true",
            "warnMetrics: true",
            "uuidFileChange: true",
            "banFormatChange: true",
            "");

    /** The userdata steps that read {@code userdata} with {@code File#list()}, which answer null on a folder it cannot list. */
    private static final String LISTING_STEPS_PENDING = ALL_OTHER_STEPS_DONE
            .replace("uuidFileChange: true", "uuidFileChange: false")
            .replace("banFormatChange: true", "banFormatChange: false");

    @Test
    public void aUserdataPathThatCannotBeListedDoesNotStopTheStart(@TempDir final Path folder) throws IOException {
        final File userdata = new File(folder.toFile(), "userdata");
        Files.write(userdata.toPath(), "a regular file where the userdata folder belongs".getBytes(StandardCharsets.UTF_8));
        assertFalse(userdata.isDirectory(), "the fixture path is a folder, so listFiles() would answer an array and "
                + "this case would prove nothing");
        Files.write(new File(folder.toFile(), "upgrades-done.yml").toPath(),
                ALL_OTHER_STEPS_DONE.getBytes(StandardCharsets.UTF_8));

        final EssenceUpgrade upgrade = new EssenceUpgrade(this.essence(folder));
        final boolean wasTesting = Essence.TESTING;
        Essence.TESTING = false;
        try {
            assertDoesNotThrow(upgrade::afterSettings,
                    "an upgrade step listed userdata without asking whether the answer was null, so a server whose "
                            + "userdata path is not a listable folder crashed inside the one-time upgrade instead of "
                            + "starting");
        } finally {
            Essence.TESTING = wasTesting;
            EssenceConfiguration.flushPendingWrites();
        }

        assertTrue(this.markers(folder).getBoolean("sanitizeAllUserFilenames", false),
                "the step marked nothing done, so the next start tries it again on a path that cannot be listed");
    }

    /**
     * The same hazard on the steps that read the folder with {@code File#list()} rather than {@code listFiles()}. Two
     * of them walk the answer with a for-each, so a folder that cannot be listed took the start down inside the
     * one-time upgrade - after the earlier migrations had already run, which leaves the owner with a plugin that
     * never finishes enabling and a half-upgraded {@code userdata}.
     *
     * <p>Both steps are left pending, so the case follows {@code afterSettings} past the first one and into the
     * second: a guard on one call site only would still throw here. Neither marker is set afterwards, because a
     * migration that converted nothing must not record itself as done on a folder it never read.</p>
     */
    @Test
    public void aUserdataPathThatCannotBeListedByFileListSkipsThoseMigrations(@TempDir final Path folder) throws IOException {
        final File userdata = new File(folder.toFile(), "userdata");
        Files.write(userdata.toPath(), "a regular file where the userdata folder belongs".getBytes(StandardCharsets.UTF_8));
        assertFalse(userdata.isDirectory(), "the fixture path is a folder, so list() would answer an array and this "
                + "case would prove nothing");
        Files.write(new File(folder.toFile(), "upgrades-done.yml").toPath(),
                LISTING_STEPS_PENDING.getBytes(StandardCharsets.UTF_8));

        final EssenceUpgrade upgrade = new EssenceUpgrade(this.essence(folder));
        final boolean wasTesting = Essence.TESTING;
        Essence.TESTING = false;
        try {
            assertDoesNotThrow(upgrade::afterSettings,
                    "a userdata step walked File#list() without asking whether the answer was null, so a server whose "
                            + "userdata path is not a listable folder crashed inside the one-time upgrade instead of "
                            + "starting");
        } finally {
            Essence.TESTING = wasTesting;
            EssenceConfiguration.flushPendingWrites();
        }

        final EssenceConfiguration markers = this.markers(folder);
        assertFalse(markers.getBoolean("uuidFileChange", false),
                "the UUID conversion recorded itself done on a folder it could not list, so the migration never runs "
                        + "again even if an operator fixes the folder");
        assertFalse(markers.getBoolean("banFormatChange", false),
                "the ban format conversion recorded itself done on a folder it could not list");
    }

    private EssenceConfiguration markers(final Path folder) {
        final EssenceConfiguration markers = new EssenceConfiguration(new File(folder.toFile(), "upgrades-done.yml"));
        markers.load();
        return markers;
    }

    private IEssence essence(final Path folder) {
        final IEssence essence = mock(IEssence.class);
        when(essence.getDataFolder()).thenReturn(folder.toFile());
        // A step that cannot list its folder now says so, and the refusal has to reach a logger the case can hold.
        when(essence.getLogger()).thenReturn(Logger.getLogger("essenceUpgradeTest"));
        return essence;
    }
}
