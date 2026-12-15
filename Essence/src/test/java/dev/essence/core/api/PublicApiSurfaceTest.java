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
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins the declared public API — everything under {@code dev.essence.api} — against the surface tag
 * {@code v1.0.4} published.
 *
 * <p>{@code dev.essence.api} is the package third-party plugins compile against: the events they listen
 * to, the services they load from Bukkit's {@code ServicesManager}, and the types those hand back. A
 * plugin is a jar somebody else built months ago against a released Essence, so a member this test no
 * longer finds is not an internal refactor: it is a {@code NoSuchMethodError} in a server's console on
 * the next restart, with a stack trace that points at the plugin rather than at the change that caused
 * it. That is why the failure message names the plugin-visible member and what it used to look like.
 *
 * <p>The manifests under {@code src/test/resources/api-surface/} were recorded by
 * {@link ApiSurfaceRecorder} from a build of tag {@code v1.0.4}, not typed by hand.
 * {@code docs/API.md} documents how to re-record them and what a change to each one means.
 *
 * <p>Additions pass. A new event, service, method or overload is compatible by construction, and this
 * test is not the place to argue about new API. The one addition that fails is a new abstract method on
 * a type a plugin implements, because that breaks every implementation that compiled before it.
 */
public class PublicApiSurfaceTest {

    private static final String PINNED = "/api-surface/official-api.txt";
    private static final String ACCEPTED = "/api-surface/official-accepted-breaks.txt";
    private static final String REACHABLE = "/api-surface/official-api-reachable-types.txt";
    private static final List<String> IMPLEMENTABLE_PACKAGES = Arrays.asList(
            "dev.essence.api.", "dev.essence.legacy.api.", "dev.essence.core.api.");

    /**
     * Guards every other assertion in this class: a manifest that was lost, truncated or shadowed by an
     * empty file would make them all pass without looking at anything.
     *
     * @throws IOException if the manifest cannot be read
     */
    @Test
    public void manifestCoversTheDeclaredApi() throws IOException {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final TreeSet<String> owners = new TreeSet<>();
        for (final String entry : pinned) {
            owners.add(ApiSurface.ownerOf(entry));
        }
        assertTrue(owners.size() >= 20,
                "the pinned manifest names " + owners.size() + " types; dev.essence.api alone ships more"
                        + " than that, so the manifest is truncated or was read from the wrong place");
        assertTrue(pinned.size() > 150, "the pinned manifest holds " + pinned.size() + " entries, which is"
                + " far fewer than the declared API has members");
        assertTrue(owners.contains("dev.essence.api.v2.services.mail.MailService"),
                "the manifest does not cover dev.essence.api.v2.services; it is pinning the wrong set");
        assertTrue(owners.contains("dev.essence.api.v2.events.UserKickEvent"),
                "the manifest does not cover dev.essence.api.v2.events; it is pinning the wrong set");
    }

    /**
     * Every pinned member must still exist with the same shape: same owner, same name, same parameter
     * types, same return type, same checked exceptions, same modifiers, same supertypes.
     *
     * <p>A member whose shape has deliberately changed can be named in {@code official-accepted-breaks.txt}
     * with a reason. That is not a way to make this test agree with the code — the entry is a written
     * decision that the published signature moved and that the release notes have to say so, and it is
     * printed on every run until the member is restored or the pin is re-recorded from a release that
     * carries the change.
     *
     * @throws Exception if a pinned type cannot be loaded or described
     */
    @Test
    public void everyPinnedMemberKeepsItsShape() throws Exception {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final Map<String, String> accepted = ApiSurface.readAccepted(ACCEPTED);
        final Map<String, List<String>> live = describeLive(pinned);
        final StringBuilder missing = new StringBuilder();
        final StringBuilder tolerated = new StringBuilder();
        for (final String entry : pinned) {
            if (containsValue(live, entry)) {
                continue;
            }
            final String reason = ApiSurface.acceptedReasonFor(accepted, entry);
            if (reason != null) {
                tolerated.append("\n  ").append(ApiSurface.keyOf(entry)).append(" — ").append(reason);
                continue;
            }
            final String key = ApiSurface.keyOf(entry);
            final List<String> current = live.get(key);
            if (current == null) {
                missing.append("\n  REMOVED  ").append(key)
                        .append("\n           was  ").append(ApiSurface.detailOf(entry));
            } else {
                missing.append("\n  CHANGED  ").append(key)
                        .append("\n           was  ").append(ApiSurface.detailOf(entry))
                        .append("\n           now  ").append(joinDetails(current));
            }
        }
        if (tolerated.length() > 0) {
            System.out.println("Declared API: breaks already declared in " + ACCEPTED + tolerated);
        }
        if (missing.length() > 0) {
            fail("dev.essence.api is the surface third-party plugins compile against, and this change breaks"
                    + " a member it published in v1.0.4. Restore the member, or restore it as a deprecated"
                    + " delegate to whatever replaced it, and add the migration note to the javadoc and to"
                    + " the PR body. Removing a published API member is a decision for the maintainer, not"
                    + " a side effect of a refactor. If that decision has been made, write it down in"
                    + " Essence/src/test/resources/api-surface/official-accepted-breaks.txt with the reason"
                    + " the release notes will carry. See docs/API.md." + missing);
        }
    }

    /**
     * A declared break that no longer describes a difference has to go, so the file cannot accumulate
     * entries that would hide the next break in the same member.
     *
     * @throws Exception if a pinned type cannot be loaded or described
     */
    @Test
    public void declaredBreaksAreStillReal() throws Exception {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final Map<String, String> accepted = ApiSurface.readAccepted(ACCEPTED);
        final Map<String, List<String>> live = describeLive(pinned);
        final StringBuilder stale = new StringBuilder();
        for (final String key : accepted.keySet()) {
            boolean stillBroken = false;
            for (final String entry : pinned) {
                if (ApiSurface.keyOf(entry).equals(key) && !containsValue(live, entry)) {
                    stillBroken = true;
                }
            }
            if (!stillBroken) {
                stale.append("\n  ").append(key).append(" — ").append(accepted.get(key));
            }
        }
        if (stale.length() > 0) {
            fail("these entries in " + ACCEPTED + " no longer describe a difference between the pin and the"
                    + " code, so they would hide the next real break in the same member. Delete them, and"
                    + " re-record the pin if it is out of date:" + stale);
        }
    }

    /**
     * A plugin can implement any public interface the declared API publishes — a custom {@code MailSender},
     * a wrapper around {@code BalanceTop} — and it can subclass any of their non-final classes. A new
     * method such a type must implement is an {@code AbstractMethodError} the first time Essence calls
     * it on the plugin's instance, so the declared API may only grow in the two directions that stay
     * compatible: {@code default} methods and {@code static} methods.
     *
     * <p>The rule is scoped to the packages that are named API. The core interfaces the legacy aliases
     * extend ({@code core.IEssence}, {@code core.IUser}, {@code core.ISettings}, {@code core.IConf}) are
     * pinned for their members but not for this: Essence is their only implementation, a plugin calls
     * them rather than implementing them, and a new getter on {@code ISettings} is how this project says
     * "the config file has one more setting".
     *
     * @throws Exception if a pinned type cannot be loaded or described
     */
    @Test
    public void noNewAbstractMemberOnATypeAPluginImplements() throws Exception {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final Map<String, String> accepted = ApiSurface.readAccepted(ACCEPTED);
        final Map<String, List<String>> live = describeLive(pinned);
        final TreeSet<String> pinnedValues = new TreeSet<>(pinned);
        final StringBuilder added = new StringBuilder();
        for (final List<String> entries : live.values()) {
            for (final String entry : entries) {
                if (!ApiSurface.isAbstractMember(entry) || pinnedValues.contains(entry)
                        || ApiSurface.acceptedReasonFor(accepted, entry) != null
                        || !isImplementablePackage(ApiSurface.ownerOf(entry))) {
                    continue;
                }
                added.append("\n  ADDED    ").append(ApiSurface.keyOf(entry))
                        .append("\n           now  ").append(ApiSurface.detailOf(entry));
            }
        }
        if (added.length() > 0) {
            fail("a plugin implements these types, so a new abstract method breaks every implementation"
                    + " written against v1.0.4 with an AbstractMethodError at call time. Make it a default"
                    + " method that keeps the old behaviour, or publish it behind a new interface that the"
                    + " old one is not required to satisfy. Additive is only additive for callers." + added);
        }
    }

    private static boolean isImplementablePackage(final String owner) {
        for (final String prefix : IMPLEMENTABLE_PACKAGES) {
            if (owner.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The declared API hands plugins types from outside {@code dev.essence.api}: a {@code User} from
     * {@code IEssence#getUser}, a {@code CommandSource} in a transaction event, a {@code Worth} from
     * {@code getWorth()}. A plugin cannot call a getter whose return type has been moved or made
     * non-public, so those types have to stay resolvable by the name the released API published, even
     * though their own members are not pinned here.
     *
     * @throws IOException if the manifest cannot be read
     */
    @Test
    public void everyTypeTheApiHandsOutIsStillReachable() throws IOException {
        final List<String> reachable = ApiSurface.readManifest(REACHABLE);
        assertTrue(reachable.size() >= 10, "the reachable-types manifest holds " + reachable.size()
                + " entries, which is fewer than the declared API references");
        final StringBuilder broken = new StringBuilder();
        for (final String name : reachable) {
            try {
                final Class<?> type = ApiSurface.load(name);
                if (!Modifier.isPublic(type.getModifiers())) {
                    broken.append("\n  NOT PUBLIC  ").append(name);
                }
            } catch (final ClassNotFoundException e) {
                broken.append("\n  GONE        ").append(name);
            }
        }
        if (broken.length() > 0) {
            fail("the declared API names these types in a signature a plugin calls, so a plugin that was"
                    + " compiled against v1.0.4 fails to link against them:" + broken);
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

    private static boolean containsValue(final Map<String, List<String>> live, final String entry) {
        final List<String> candidates = live.get(ApiSurface.keyOf(entry));
        return candidates != null && candidates.contains(entry);
    }

    private static String joinDetails(final List<String> entries) {
        final StringBuilder text = new StringBuilder();
        for (final String entry : entries) {
            if (text.length() > 0) {
                text.append(" / ");
            }
            text.append(ApiSurface.detailOf(entry));
        }
        return text.toString();
    }
}
