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
package dev.essence.core.geoip;

import dev.essence.core.Essence;
import dev.essence.core.adventure.AdventureFacet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Logger;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what a database download that dies part-way leaves on disk.
 *
 * <p>{@code GeoIPListener#downloadDatabase} opened the target file before the copy finished, so a download that dies
 * mid-copy — a dropped connection, a truncated archive — left an empty or partial {@code GeoIP2-Country.mmdb} behind.
 * The next start sees the file exists, {@code database.download-if-missing} stops applying, the update branch waits for
 * its thirty days, and the reader fails on the file: geolocation stays off until an operator deletes it by hand. A
 * failed <em>update</em> is worse, because it truncates a database that was working.</p>
 *
 * <p>The download URL is a {@code file:} URL pointing at a gzip archive cut off part-way, so the copy reaches the same
 * read that a dropped connection would and dies there — deterministic, and no network is involved.</p>
 */
public class GeoIpDownloadLeavesNoDatabaseTest {

    @TempDir
    File dataFolder;

    private Essence ess;
    private String downloadUrl;

    @BeforeEach
    public void mockPlugin() throws IOException {
        final AdventureFacet facet = mock(AdventureFacet.class);
        when(facet.miniToLegacy(anyString())).thenReturn("message");
        this.ess = mock(Essence.class);
        when(this.ess.getLogger()).thenReturn(Logger.getLogger("geoip-download-test"));
        when(this.ess.getAdventureFacet()).thenReturn(facet);

        final File archive = new File(this.dataFolder, "GeoLite2-Country.tar.gz");
        Files.write(archive.toPath(), truncatedGzip());
        this.downloadUrl = "file:" + archive.getAbsolutePath();
    }

    @AfterEach
    public void quiet() {
        // Nothing to close: the fixture is files on disk.
    }

    @Test
    public void aDownloadThatDiesMidCopyLeavesNoDatabaseBehind() throws Exception {
        this.writeConfig(true);

        this.reload();

        final File database = new File(this.dataFolder, "GeoIP2-Country.mmdb");
        assertFalse(database.exists(), "a download that died mid-copy left " + database.length() + " bytes at "
                + database.getName() + ": the next start sees the file exists, stops trying to download it, and the"
                + " reader fails on it, so geolocation stays off until an operator deletes it by hand");
        assertFalse(new File(this.dataFolder, "GeoIP2-Country.mmdb.tmp").exists(),
                "a download that died mid-copy left its temporary file behind");
    }

    @Test
    public void aFailedUpdateKeepsTheDatabaseThatWasWorking() throws Exception {
        this.writeConfig(false);
        final File database = new File(this.dataFolder, "GeoIP2-Country.mmdb");
        final byte[] working = "a database that was working".getBytes(StandardCharsets.UTF_8);
        Files.write(database.toPath(), working);
        assertTrue(database.setLastModified(System.currentTimeMillis() - 5L * 24 * 3600 * 1000),
                "the fixture could not age the database, so no update would be attempted");

        this.reload();

        assertArrayEquals(working, Files.readAllBytes(database.toPath()),
                "a failed update replaced the database that was working, so a server that had geolocation loses it to an"
                        + " interrupted download");
    }

    private static boolean assertTrue(final boolean condition, final String message) {
        org.junit.jupiter.api.Assertions.assertTrue(condition, message);
        return true;
    }

    private void writeConfig(final boolean downloadIfMissing) throws IOException {
        final String yml = "database:\n"
                + "  download-url: '" + this.downloadUrl + "'\n"
                + "  download-url-city: '" + this.downloadUrl + "'\n"
                + "  license-key: 'test-key'\n"
                + "  download-if-missing: " + downloadIfMissing + "\n"
                + "  show-cities: false\n"
                + "  update:\n"
                + "    enable: true\n"
                + "    by-every-x-days: 0\n"
                + "enable-locale: false\n"
                + "show-on-login: false\n"
                + "show-on-whois: false\n";
        Files.write(new File(this.dataFolder, "geoip.yml").toPath(), yml.getBytes(StandardCharsets.UTF_8));
    }

    private void reload() {
        final GeoIPListener listener = new GeoIPListener(this.ess, this.dataFolder);
        listener.reloadConfig();
        listener.onDisable();
    }

    /** A real gzip stream over a tar-shaped member, then cut in half so a read dies part-way. */
    private static byte[] truncatedGzip() throws IOException {
        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        final int memberLength = 4096;
        final byte[] member = new byte[memberLength];
        java.util.Arrays.fill(member, (byte) 'm');
        payload.write(member);
        final ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (final OutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write(payload.toByteArray());
        }
        final byte[] whole = compressed.toByteArray();
        final byte[] cut = new byte[whole.length / 2];
        System.arraycopy(whole, 0, cut, 0, cut.length);
        return cut;
    }
}
