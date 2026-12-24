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
package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Settings;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.commands.WarpNotFoundException;
import dev.essence.core.config.EssenceConfiguration;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Reports configuration the plugin is silently tolerating, one actionable line per finding.
 *
 * <p>Each check reads the fact the plugin already holds and names what it will cost the player who trusts the file.
 * The count ends the run, and a clean configuration answers with one line, because a command that says nothing is
 * indistinguishable from a command that is broken.</p>
 */
public class DoctorCommand extends EssenceTreeNode {

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.essence.doctor");
    }

    public DoctorCommand() {
        super("doctor");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.essence.doctor")) {
            sender.sendTl("noPerm", "essence.essence.doctor");
            return;
        }

        int checks = 0;
        int findings = 0;

        checks++;
        findings += this.checkWarps(sender);
        checks++;
        findings += this.checkKitCosts(sender);

        if (findings == 0) {
            sender.sendTl("doctorClean", String.valueOf(checks), checks == 1 ? "" : "s");
            return;
        }
        sender.sendTl("doctorSummary", String.valueOf(findings), String.valueOf(checks));
    }

    /**
     * Reports every warp whose world is not loaded, and answers how many it found.
     *
     * <p>Such a warp is listed by {@code /warp} and refuses the moment a player asks for it, which reads to the player
     * as a warp that does not exist at all.</p>
     *
     * @param sender the console or player to answer
     * @return the number of findings this check reported
     */
    private int checkWarps(final CommandSource sender) {
        int findings = 0;
        for (final String warp : ess.getWarps().getList()) {
            if (this.resolves(warp)) {
                continue;
            }
            final String world = ess.getWarps().getWarpWorld(warp);
            sender.sendTl("doctorWarpWorldMissing", warp, world == null || world.isEmpty() ? "-" : world);
            findings++;
        }
        return findings;
    }

    /**
     * Reports every kit price the file holds and the plugin could not read, and answers how many it found.
     *
     * <p>{@code Settings} scrubs a {@code command-costs} value and parses it as a number, and drops the key when that
     * fails: the kit is then free, and the only trace is one load-time warning that names neither the key path nor the
     * consequence. Holding the raw node against the parsed map is what recovers that fact at any later moment. The
     * shared {@code kit-kit} price is checked too, because an unreadable value there makes every kit without its own
     * price free. A key written with a leading slash is reported as well: {@code Settings} stores it under the slash
     * key while the lookup never reads it, so the price is lost.</p>
     *
     * @param sender the console or player to answer
     * @return the number of findings this check reported
     */
    private int checkKitCosts(final CommandSource sender) throws Exception {
        final EssenceConfiguration config = ((Settings) ess.getSettings()).getConfig();
        final CommentedConfigurationNode costs = config.getSection("command-costs");
        if (costs == null) {
            return 0;
        }

        int findings = 0;
        for (final Object rawKey : costs.childrenMap().keySet()) {
            final String writtenKey = String.valueOf(rawKey);
            if (!writtenKey.startsWith("/")) {
                continue;
            }
            sender.sendTl("doctorKitCostSlashKey", writtenKey, writtenKey.substring(1));
            findings++;
        }
        final CommentedConfigurationNode shared = costs.node("kit-kit");
        if (!shared.virtual()) {
            final String written = shared.getString();
            if (written != null && !written.trim().isEmpty() && !this.readsAsNumber(written)) {
                sender.sendTl("doctorKitFamilyCostUnreadable", written, "command-costs.kit-kit");
                findings++;
            }
        }
        for (final String kit : ess.getKits().getKitKeys()) {
            final String key = "kit-" + kit.toLowerCase(Locale.ENGLISH);
            final CommentedConfigurationNode node = costs.node(key);
            if (node.virtual()) {
                continue;
            }
            final String written = node.getString();
            if (written == null || written.trim().isEmpty()) {
                continue;
            }
            if (this.readsAsNumber(written)) {
                continue;
            }
            sender.sendTl("doctorKitCostUnreadable", kit, written, "command-costs." + key);
            findings++;
        }
        return findings;
    }

    /**
     * Answers whether {@code Settings} could have parsed this value, by scrubbing it exactly as {@code Settings} does.
     *
     * <p>The guard is the parse, not the served cost: a kit the owner priced at zero on purpose parses to zero, and
     * reporting it would be a false finding about a decision they made. The one thing this reports is a price the
     * plugin dropped, which is a price nobody can see.</p>
     *
     * @param written the value as the file holds it
     * @return true when {@code Double.parseDouble} accepts the scrubbed value
     */
    private boolean readsAsNumber(final String written) {
        final String scrubbed = written.trim()
                .replace("$", "")
                .replace(ess.getSettings().getCurrencySymbol(), "")
                .replaceAll("\\W", "");
        try {
            Double.parseDouble(scrubbed);
            return true;
        } catch (final NumberFormatException notANumber) {
            return false;
        }
    }

    /** Answers whether the warp's recorded location resolves, which is what {@code /warp} needs and the file may not. */
    private boolean resolves(final String warp) {
        try {
            ess.getWarps().getWarp(warp);
            return true;
        } catch (final WarpNotFoundException notSetUp) {
            return false;
        }
    }

    @Override
    protected List<String> tabComplete(final CommandSource sender, final String commandLabel, final String[] args) {
        return Collections.emptyList();
    }
}
