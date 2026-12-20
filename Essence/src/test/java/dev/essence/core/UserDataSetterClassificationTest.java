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

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fails when a setter is added to {@link UserData} without a decision about the write it makes.
 *
 * <p>The same flaw was fixed five times before anyone called it the flaw: a setter ended in {@code config.save()}, the
 * queued write that only logs a refusal, so the store served a value the player's file never took. The five repairs are
 * in the table below; this case is what stops the sixth from being found by a player instead of by CI. The rule and the
 * reasons live in {@code docs/USERDATA_WRITES.md}.</p>
 *
 * <p>Every public, non-final {@code void} method {@link UserData} declares has to be in {@link #SETTERS} with one of
 * three classifications:</p>
 *
 * <ul>
 *   <li>{@code WRITES} — goes through {@code config.writeNow()}, restores what it changed when the file refuses, and
 *       throws so the caller can answer;</li>
 *   <li>{@code EXEMPT: <reason>} — keeps a queued write, or writes without throwing, for the stated reason;</li>
 *   <li>{@code NO_FILE_WRITE: <reason>} — delegates to another row or changes memory only.</li>
 * </ul>
 *
 * <p>The guard is on the <em>names</em>, deliberately: a renamed setter fails it too, because a rename is a fresh
 * decision about which class it belongs to rather than a change the guard can wave through. A final method is out of
 * scope — {@code reset}, {@code cleanup}, {@code reloadConfig} and {@code applyCandidate} are the class's lifecycle, not
 * a field a player is told about.</p>
 */
public class UserDataSetterClassificationTest {

    private static final Map<String, String> SETTERS = new LinkedHashMap<>();

    static {
        SETTERS.put("setMoney", "WRITES");
        SETTERS.put("setHome", "WRITES");
        SETTERS.put("delHome", "WRITES");
        SETTERS.put("renameHome", "WRITES");
        SETTERS.put("setNickname", "WRITES");
        SETTERS.put("setUnlimited", "WRITES");
        SETTERS.put("clearAllPowertools", "WRITES");
        SETTERS.put("setPowertool", "WRITES");
        SETTERS.put("setLastLocation", "EXEMPT: writes through the refusing path but never throws - a /back point is a record, so a refusal is a WARNING naming the player and the point stays in memory");
        SETTERS.put("setLogoutLocation", "EXEMPT: writes through the refusing path but never throws - the quit point /back returns to, refused writes are a WARNING naming the player");
        SETTERS.put("setLastWorldSeen", "EXEMPT: bookkeeping written by the move listener; no reply mentions it");
        SETTERS.put("setLastTeleportTimestamp", "EXEMPT: writes through the refusing path but never throws: a cooldown is a limit, so the stamp stays in memory and the refusal is a WARNING naming the player (#455)");
        SETTERS.put("setLastHealTimestamp", "EXEMPT: writes through the refusing path but never throws: the /heal cooldown is a limit, so the stamp stays in memory and a refusal is a WARNING naming the player");
        SETTERS.put("setJail", "WRITES");
        SETTERS.put("setMails", "NO_FILE_WRITE: changes the in-memory list only; the caller writes");
        SETTERS.put("setMailList", "WRITES");
        SETTERS.put("setTeleportEnabled", "WRITES");
        SETTERS.put("setAutoTeleportEnabled", "WRITES");
        SETTERS.put("setGeoLocation", "EXEMPT: written by the GeoIP lookup; no reply mentions it");
        SETTERS.put("setIgnoredPlayers", "NO_FILE_WRITE: delegates to setIgnoredPlayerUUIDs");
        SETTERS.put("setIgnoredPlayerUUIDs", "EXEMPT: no caller outside this class; the list form behind setIgnoredPlayers, kept for the legacy API");
        SETTERS.put("setIgnoredPlayer", "WRITES");
        SETTERS.put("setGodModeEnabled", "WRITES");
        SETTERS.put("setFlyModeEnabled", "WRITES");
        SETTERS.put("setMuted", "WRITES");
        SETTERS.put("setMuteState", "WRITES");
        SETTERS.put("setMuteReason", "WRITES");
        SETTERS.put("setMuteTimeout", "WRITES");
        SETTERS.put("setJailed", "EXEMPT: no caller outside this class; the cell, timeout and online time are written by the setJailState aggregate, which writes and throws");
        SETTERS.put("setJailState", "WRITES");
        SETTERS.put("setJailTimeout", "EXEMPT: no caller outside this class; written through setJailState, which writes and throws");
        SETTERS.put("setOnlineJailedTime", "EXEMPT: no caller outside this class; written through setJailState, which writes and throws");
        SETTERS.put("setLastLogin", "WRITES");
        SETTERS.put("setLastLogout", "WRITES");
        SETTERS.put("_setAfk", "EXEMPT: reached from the move, interact and chat listeners, the auto-AFK timer and the quit path, so a throw lands in Bukkit scheduling on every step; the join flow clears the flag before anything reads it");
        SETTERS.put("setSocialSpyEnabled", "WRITES");
        SETTERS.put("setNPC", "EXEMPT: a marker set by the join flow; no reply mentions it");
        SETTERS.put("setLastAccountName", "EXEMPT: bookkeeping written on join; no reply mentions it");
        SETTERS.put("setPowerToolsEnabled", "WRITES");
        SETTERS.put("setKitTimestamp", "WRITES");
        SETTERS.put("addCommandCooldown", "WRITES");
        SETTERS.put("setAcceptingPay", "WRITES");
        SETTERS.put("setPromptingPayConfirm", "WRITES");
        SETTERS.put("setPromptingClearConfirm", "WRITES");
        SETTERS.put("setLastMessageReplyRecipient", "NO_FILE_WRITE: changes an in-memory flag only; the caller writes");
        SETTERS.put("setBaltopExemptCache", "WRITES");
        SETTERS.put("addPastUsername", "EXEMPT: legacy API surface with no player waiting on a reply");
        SETTERS.put("setShouting", "WRITES");
        SETTERS.put("save", "EXEMPT: the whole-file queued save itself, which every write-and-throw setter already replaced for the values a player is told about");
        SETTERS.put("startTransaction", "NO_FILE_WRITE: opens a transaction; the write belongs to the caller that closes it");
        SETTERS.put("stopTransaction", "NO_FILE_WRITE: closes a transaction; the write belongs to the caller that opened it");
        SETTERS.put("setConfigProperty", "NO_FILE_WRITE: delegates to setConfigPropertyRaw");
        SETTERS.put("setConfigPropertyRaw", "EXEMPT: legacy API surface for arbitrary keys; the caller owns the answer");
    }

    @Test
    public void everySetterHasAClassification() {
        final TreeSet<String> declared = new TreeSet<>();
        for (final Method method : UserData.class.getDeclaredMethods()) {
            if (Modifier.isPublic(method.getModifiers())
                    && !Modifier.isFinal(method.getModifiers())
                    && !Modifier.isStatic(method.getModifiers())
                    && method.getReturnType() == Void.TYPE) {
                declared.add(method.getName());
            }
        }

        assertEquals(new TreeSet<>(SETTERS.keySet()), declared,
                "a public void setter was added to, removed from or renamed in UserData without a decision about the "
                        + "write it makes. Classify it in docs/USERDATA_WRITES.md and add the row here: WRITES when it "
                        + "goes through writeNow and throws so the caller can answer, EXEMPT with the reason when it "
                        + "keeps a queued write, NO_FILE_WRITE with the reason when the write belongs to its caller");
    }

    @Test
    public void everyClassificationIsOneOfTheThreeAndExemptionsCarryAReason() {
        final List<String> malformed = new ArrayList<>();
        for (final Map.Entry<String, String> entry : SETTERS.entrySet()) {
            final String classification = entry.getValue();
            if (classification.equals("WRITES")) {
                continue;
            }
            if (!classification.startsWith("EXEMPT: ") && !classification.startsWith("NO_FILE_WRITE: ")) {
                malformed.add(entry.getKey() + " -> " + classification);
                continue;
            }
            final String reason = classification.substring(classification.indexOf(':') + 1).trim();
            if (reason.length() < 10) {
                malformed.add(entry.getKey() + " -> " + classification);
            }
        }

        assertTrue(malformed.isEmpty(),
                "a classification that is not WRITES has to say why, or the next reader has to re-litigate it: "
                        + malformed);
    }

    @Test
    public void theFiveRepairsAreOnTheRefusingPath() {
        assertOnTheRefusingPath("setPowertool");
        assertOnTheRefusingPath("clearAllPowertools");
        assertOnTheRefusingPath("setIgnoredPlayer");
        assertOnTheRefusingPath("setFlyModeEnabled");
        assertOnTheRefusingPath("setUnlimited");
    }

    private static void assertOnTheRefusingPath(final String setter) {
        assertEquals("WRITES", SETTERS.get(setter),
                setter + " was repaired to write before it serves, and a later edit demoted it in the table");
    }
}
