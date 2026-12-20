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

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.IEssence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that the two userdata conversions mark themselves done only when the files they rewrite were actually written.
 *
 * <p>Both steps end by stamping their marker in {@code upgrades-done.yml}, and both used {@code blockingSave()} to do
 * the rewriting - the call that only logs a refusal. So a server whose user files could not be written recorded the
 * conversion as finished with the old format still on disk: the mail list is read as an empty inbox, and the
 * camel-case settings are never read again by anything, on that start or any later one. The steps are one-shot, so
 * nothing retries them.</p>
 *
 * <p>The same marker is stamped when the {@code userdata} folder exists but cannot be listed: {@code listFiles()}
 * answers {@code null} there, the loop converts nothing, and the step then claims it converted every file. The
 * fixture for that door cannot be {@code userdata} as a regular file - {@code isDirectory()} refuses that path before
 * the listing is ever asked for - so the case removes the folder's read permission and asserts first that the listing
 * really answers {@code null}, which is what makes it fail loudly rather than pass quietly on a platform where the
 * permission does not bite.</p>
 *
 * <p>The markers file is pre-filled so every other step is already recorded done, which leaves only the conversion
 * under test running. The plugin is a double and no server is mocked.</p>
 */
public class EssenceUpgradeUserdataMarkerTest {

    private static final String USER_FILE = "069a79f4-44e9-4726-a5be-fca90e38aaf5.yml";

    /** Every step {@code afterSettings} runs, except the ones a case leaves pending. */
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

    /** Both conversions left pending, for the case that reads them together. */
    private static final String BOTH_USERDATA_STEPS_PENDING = ALL_OTHER_STEPS_DONE
            .replace("updateUsersMailList: true", "updateUsersMailList: false")
            .replace("updateUsersStupidLegacyPathNames: true", "updateUsersStupidLegacyPathNames: false");

    private static final String LEGACY_USER_FILE = String.join(System.lineSeparator(),
            "lastAccountName: Notch",
            "muteReason: griefing",
            "mail:",
            "- welcome to the server",
            "");

    @Test
    public void aRefusedMailWriteLeavesTheMailMarkerOff(@TempDir final Path folder) throws IOException {
        final File userFile = this.fixture(folder, ALL_OTHER_STEPS_DONE
                .replace("updateUsersMailList: true", "updateUsersMailList: false"));
        assertRefuses(userFile);

        this.runUpgrade(folder);

        assertFalse(this.markers(folder).getBoolean("updateUsersMailList", false),
                "the mail list conversion recorded itself done although the user file it had to rewrite could not be "
                        + "written, so " + USER_FILE + " still holds the old string list and no later start converts it: "
                        + "the player's /mail reads an empty inbox and their mail is gone");
        final List<String> mail = this.reload(userFile).getList("mail", String.class);
        assertEquals(1, mail.size(), "the file was meant to be left in the format it arrived in");
        assertEquals("welcome to the server", mail.get(0),
                "the legacy mail text is not what survived the refused write, so this case is not reading the file it "
                        + "refused");
    }

    @Test
    public void aRefusedKeyRenameWriteLeavesTheKeysMarkerOff(@TempDir final Path folder) throws IOException {
        final File userFile = this.fixture(folder, ALL_OTHER_STEPS_DONE
                .replace("updateUsersStupidLegacyPathNames: true", "updateUsersStupidLegacyPathNames: false"));
        assertRefuses(userFile);

        this.runUpgrade(folder);

        assertFalse(this.markers(folder).getBoolean("updateUsersStupidLegacyPathNames", false),
                "the legacy key conversion recorded itself done although the user file it had to rewrite could not be "
                        + "written, so " + USER_FILE + " keeps muteReason and no later start renames it");
        final EssenceConfiguration reloaded = this.reload(userFile);
        assertEquals("griefing", reloaded.getString("muteReason", null),
                "the legacy key is not what survived the refused write, so this case is not reading the file it refused");
        assertNull(reloaded.getString("mute-reason", null),
                "the renamed key was written although the disk refused the write");
    }

    @Test
    public void anUnlistableUserdataFolderLeavesBothMarkersOff(@TempDir final Path folder) throws IOException {
        final File userdata = new File(folder.toFile(), "userdata");
        assertTrue(userdata.mkdirs(), "the fixture folder could not be created");
        final File userFile = new File(userdata, USER_FILE);
        Files.write(userFile.toPath(), LEGACY_USER_FILE.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(folder.toFile(), "upgrades-done.yml").toPath(),
                BOTH_USERDATA_STEPS_PENDING.getBytes(StandardCharsets.UTF_8));
        final byte[] before = Files.readAllBytes(userFile.toPath());

        assertTrue(userdata.setReadable(false), "the fixture folder stayed readable");
        try {
            assertTrue(userdata.isDirectory(), "the fixture path is not a folder, so the step would refuse it before "
                    + "ever asking for a listing and this case would prove nothing");
            assertNull(userdata.listFiles(), "the fixture folder can still be listed, so nothing here reaches the "
                    + "conversion this case is about");
            this.runUpgrade(folder);
        } finally {
            assertTrue(userdata.setReadable(true), "the fixture folder stayed unreadable");
        }

        final EssenceConfiguration markers = this.markers(folder);
        assertFalse(markers.getBoolean("updateUsersMailList", false),
                "the mail list conversion recorded itself done on a userdata folder it could not list, so nothing was "
                        + "converted and nothing ever will be");
        assertFalse(markers.getBoolean("updateUsersStupidLegacyPathNames", false),
                "the legacy key conversion recorded itself done on a userdata folder it could not list");
        assertArrayEqualsBytes(before, Files.readAllBytes(userFile.toPath()),
                "the user file changed although the folder could not be listed");
    }

    @Test
    public void theNextStartConvertsOnceAfterARefusedWrite(@TempDir final Path folder) throws IOException {
        final File userFile = this.fixture(folder, ALL_OTHER_STEPS_DONE
                .replace("updateUsersMailList: true", "updateUsersMailList: false")
                .replace("updateUsersStupidLegacyPathNames: true", "updateUsersStupidLegacyPathNames: false"));
        assertRefuses(userFile);
        this.runUpgrade(folder);
        assertTrue(userFile.setWritable(true), "the fixture file stayed read-only");

        this.runUpgrade(folder);

        final EssenceConfiguration converted = this.reload(userFile);
        final List<MailMessage> mail = converted.getList("mail", MailMessage.class);
        assertEquals(1, mail.size(), "the retried conversion wrote the mail list " + mail.size() + " times");
        assertEquals("welcome to the server", mail.get(0).getMessage(),
                "the retried conversion lost the mail text it was meant to keep");
        assertEquals("griefing", converted.getString("mute-reason", null), "the retried conversion did not rename the "
                + "legacy key");
        final EssenceConfiguration markers = this.markers(folder);
        assertTrue(markers.getBoolean("updateUsersMailList", false),
                "the conversion succeeded on the second start but did not record itself done, so it runs again");
        assertTrue(markers.getBoolean("updateUsersStupidLegacyPathNames", false),
                "the key conversion succeeded on the second start but did not record itself done");

        final byte[] once = Files.readAllBytes(userFile.toPath());
        this.runUpgrade(folder);
        assertArrayEqualsBytes(once, Files.readAllBytes(userFile.toPath()),
                "a third start rewrote a file that was already converted");
    }

    /**
     * Proves the disk refuses this file before a case depends on it: the whole premise is that the conversion's write
     * is refused, and a fixture that quietly stays writable turns every assertion below it into a passing one.
     *
     * @param userFile the file to make unwritable
     */
    private static void assertRefuses(final File userFile) throws IOException {
        assertTrue(userFile.setWritable(false), "the fixture file stayed writable");
        final EssenceConfiguration probe = new EssenceConfiguration(userFile);
        probe.load();
        probe.setProperty("probe", true);
        assertFalse(probe.writeNow("the fixture probe"), "the disk accepted a write to the file this case needs "
                + "refused, so nothing below it is evidence");
    }

    private static void assertArrayEqualsBytes(final byte[] expected, final byte[] actual, final String message) {
        assertTrue(java.util.Arrays.equals(expected, actual), message);
    }

    private File fixture(final Path folder, final String markers) throws IOException {
        final File userdata = new File(folder.toFile(), "userdata");
        assertTrue(userdata.mkdirs(), "the fixture folder could not be created");
        final File userFile = new File(userdata, USER_FILE);
        Files.write(userFile.toPath(), LEGACY_USER_FILE.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(folder.toFile(), "upgrades-done.yml").toPath(), markers.getBytes(StandardCharsets.UTF_8));
        return userFile;
    }

    private void runUpgrade(final Path folder) {
        final EssenceUpgrade upgrade = new EssenceUpgrade(this.essence(folder));
        final boolean wasTesting = Essence.TESTING;
        Essence.TESTING = false;
        try {
            upgrade.afterSettings();
        } finally {
            Essence.TESTING = wasTesting;
            EssenceConfiguration.flushPendingWrites();
        }
    }

    private EssenceConfiguration reload(final File userFile) {
        final EssenceConfiguration config = new EssenceConfiguration(userFile);
        config.load();
        return config;
    }

    private EssenceConfiguration markers(final Path folder) {
        final EssenceConfiguration markers = new EssenceConfiguration(new File(folder.toFile(), "upgrades-done.yml"));
        markers.load();
        return markers;
    }

    private IEssence essence(final Path folder) {
        final IEssence essence = mock(IEssence.class);
        when(essence.getDataFolder()).thenReturn(folder.toFile());
        when(essence.getLogger()).thenReturn(Logger.getLogger("essenceUpgradeUserdataMarkerTest"));
        return essence;
    }
}
