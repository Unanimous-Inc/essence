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
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.hud.Hud;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Toggles a player's HUD scoreboard, boss bar and tab list and reports which sections are showing. */
public class Commandhud extends EssenceCommand {

    private static final String NODE = "essence.hud";

    public Commandhud() {
        super("hud");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args)
            throws Exception {
        if (!sender.isAuthorized(NODE)) {
            throw new TranslatableException("noPerm", NODE);
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("onlyPlayers", commandLabel);
        }
        final Player player = sender.getPlayer();
        final Hud hud = ((Essence) this.ess).getHud();
        if (args.length >= 1 && "status".equalsIgnoreCase(args[0])) {
            sender.sendTl("hudStatus", state(hud.visible(player, Hud.Section.SCOREBOARD)),
                    state(hud.visible(player, Hud.Section.BOSSBAR)),
                    state(hud.visible(player, Hud.Section.TABLIST)));
            return;
        }
        if (args.length == 0) {
            final boolean target = !hud.anyVisible(player);
            store(sender, hud, player, null, target);
            return;
        }
        final String first = args[0].toLowerCase(Locale.ENGLISH);
        if ("on".equals(first) || "off".equals(first)) {
            if (args.length > 1) {
                throw new NotEnoughArgumentsException();
            }
            store(sender, hud, player, null, "on".equals(first));
            return;
        }
        final Hud.Section section = Hud.Section.fromName(first);
        if (section == null) {
            throw new TranslatableException("hudSectionUnknown", args[0]);
        }
        final boolean target;
        if (args.length == 1) {
            target = !hud.preference(player.getUniqueId(), section);
        } else if (args.length == 2) {
            final String flag = args[1].toLowerCase(Locale.ENGLISH);
            if (!"on".equals(flag) && !"off".equals(flag)) {
                throw new TranslatableException("hudBadState", args[1]);
            }
            target = "on".equals(flag);
        } else {
            throw new NotEnoughArgumentsException();
        }
        store(sender, hud, player, section, target);
    }

    private static void store(final CommandSource sender, final Hud hud, final Player player,
            final Hud.Section section, final boolean target) throws Exception {
        try {
            if (section == null) {
                hud.setAll(player.getUniqueId(), target);
            } else {
                hud.setSection(player.getUniqueId(), section, target);
            }
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("hudWriteRefused", refused.getMessage());
        }
        hud.apply(player);
        if (section == null) {
            sender.sendTl("hudToggled", state(target));
        } else {
            sender.sendTl("hudSectionToggled", section.key(), state(target));
        }
    }

    private static String state(final boolean on) {
        return on ? "on" : "off";
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel,
            final String[] args) {
        if (args.length == 1) {
            return Arrays.asList("on", "off", "status", "scoreboard", "bossbar", "tablist");
        }
        if (args.length == 2 && Hud.Section.fromName(args[0]) != null) {
            return Arrays.asList("on", "off");
        }
        return Collections.emptyList();
    }
}
