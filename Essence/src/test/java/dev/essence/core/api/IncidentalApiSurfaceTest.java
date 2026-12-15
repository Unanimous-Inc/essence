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
package dev.essence.core.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Watches the surface that is public in practice without being declared API: the utilities a plugin
 * reaches by casting what a getter handed it, and the interfaces the {@code dev.essence.legacy.api}
 * aliases extend.
 *
 * <p>This is a warning list, not a contract, and it is a separate file from
 * {@link PublicApiSurfaceTest}'s for that reason. The declared API may only ever grow; this surface is
 * allowed to change, because the alternative — freezing every public utility in core — would stop the
 * project maintaining its own code. What is not allowed is changing it <em>by accident</em>. A change
 * here fails this test until whoever makes it opens
 * {@code src/test/resources/api-surface/incidental-accepted-breaks.txt} and writes down, in one line,
 * which member moved and why a plugin is safe. That one line is the whole mechanism: it makes the
 * break visible in the diff, nameable in the release notes, and impossible to ship unremarked.
 *
 * <p>Every entry in that file is printed on every run, so a tolerated break cannot quietly become
 * permanent furniture. Once a member is restored, or the next release has documented the break and the
 * pin is re-recorded from it, the entry must be deleted — a stale entry fails this test too.
 *
 * <p>The manifest was recorded by {@link ApiSurfaceRecorder} from a build of tag {@code v1.0.4}.
 *
 * <p>The types are the ones a plugin can hold rather than the ones a package name declares: the
 * concrete stores behind {@code getKits}/{@code getJails}/{@code getWarps}/{@code getWorth}, plus
 * {@code User} from {@code getUser}, {@code I18n} from {@code getI18n} and the {@code CommandSource}
 * a transaction event hands back. Between this list and the declared-API pin, every member a plugin can
 * name by calling something Essence returned is covered by one of the two.
 */
public class IncidentalApiSurfaceTest {

    private static final String PINNED = "/api-surface/incidental-api.txt";
    private static final String ACCEPTED = "/api-surface/incidental-accepted-breaks.txt";

    /**
     * Guards the other assertions: an empty manifest would make this test pass while watching nothing.
     *
     * @throws IOException if the manifest cannot be read
     */
    @Test
    public void manifestCoversTheIncidentalSurface() throws IOException {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final TreeSet<String> owners = new TreeSet<>();
        for (final String entry : pinned) {
            owners.add(ApiSurface.ownerOf(entry));
        }
        assertTrue(owners.contains("dev.essence.core.utils.NumberUtil"),
                "the watch list does not cover NumberUtil, which is the utility plugins reach most");
        assertTrue(owners.contains("dev.essence.core.Kits"), "the watch list does not cover Kits");
        assertTrue(owners.contains("dev.essence.core.User"),
                "the watch list does not cover User, which is what IEssence#getUser hands a plugin");
        assertTrue(pinned.size() > 200, "the watch list holds " + pinned.size() + " entries, which is far"
                + " fewer than the eight types it names declare");
    }

    /**
     * Every watched member must still exist, unless the break is declared in the accepted file.
     *
     * @throws Exception if a watched type cannot be loaded or described
     */
    @Test
    public void everyWatchedMemberStillExistsOrIsDeclared() throws Exception {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final Map<String, String> accepted = ApiSurface.readAccepted(ACCEPTED);
        final Map<String, List<String>> live = describeLive(pinned);
        final StringBuilder undeclared = new StringBuilder();
        final StringBuilder tolerated = new StringBuilder();
        for (final String entry : pinned) {
            final String key = ApiSurface.keyOf(entry);
            final List<String> current = live.get(key);
            final boolean present = current != null && current.contains(entry);
            if (present) {
                continue;
            }
            final String reason = accepted.get(key);
            if (reason != null) {
                tolerated.append("\n  ").append(key).append(" — ").append(reason);
                continue;
            }
            undeclared.append("\n  ").append(entry);
        }
        if (tolerated.length() > 0) {
            System.out.println("Incidental surface: breaks already declared in " + ACCEPTED + tolerated);
        }
        if (undeclared.length() > 0) {
            fail("this member is public and a plugin can reach it through what a getter returned, so"
                    + " changing it breaks a plugin that compiled against v1.0.4 even though nothing"
                    + " declared it API. Either restore it, or declare the break by adding a line"
                    + " '<owner>#<member>|<why a plugin is safe>' to"
                    + " Essence/src/test/resources/api-surface/incidental-accepted-breaks.txt and mention"
                    + " it in the PR body and the release notes. See docs/API.md." + undeclared);
        }
    }

    /**
     * An accepted break that no longer describes a difference has to go: either the member was restored
     * and the entry is stale, or the pin was re-recorded and now carries the new shape.
     *
     * @throws Exception if a watched type cannot be loaded or described
     */
    @Test
    public void acceptedBreaksDoNotGoStale() throws Exception {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final Map<String, String> accepted = ApiSurface.readAccepted(ACCEPTED);
        final Map<String, List<String>> live = describeLive(pinned);
        final StringBuilder stale = new StringBuilder();
        for (final String key : accepted.keySet()) {
            boolean stillBroken = false;
            for (final String entry : pinned) {
                if (!ApiSurface.keyOf(entry).equals(key)) {
                    continue;
                }
                final List<String> current = live.get(key);
                if (current == null || !current.contains(entry)) {
                    stillBroken = true;
                }
            }
            if (!stillBroken) {
                stale.append("\n  ").append(key).append(" — ").append(accepted.get(key));
            }
        }
        if (stale.length() > 0) {
            fail("these entries in " + ACCEPTED + " no longer describe a difference between the pin and"
                    + " the code, so they would hide the next real break in the same member. Delete them"
                    + " and, if the pin is out of date, re-record it:" + stale);
        }
    }

    private static Map<String, List<String>> describeLive(final List<String> pinned) throws ClassNotFoundException {
        final Map<String, List<String>> live = new TreeMap<>();
        final TreeSet<String> owners = new TreeSet<>();
        for (final String entry : pinned) {
            owners.add(ApiSurface.ownerOf(entry));
        }
        for (final String owner : owners) {
            for (final String entry : ApiSurface.describe(ApiSurface.load(owner))) {
                live.computeIfAbsent(ApiSurface.keyOf(entry), key -> new ArrayList<>()).add(entry);
            }
        }
        return live;
    }
}
