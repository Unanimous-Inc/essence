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
import dev.essence.core.anticheat.Anticheat;
import dev.essence.core.anticheat.AntiCheatHooks;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The anticheat module's operator command: {@code /anticheat status} lists the hooked anti-cheat plugins and
 * {@code /anticheat reload} detects them again.
 */
public class Commandanticheat extends EssenceCommand {

    public Commandanticheat() {
        super("anticheat");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args)
            throws Exception {
        final Anticheat anticheat = ((Essence) this.ess).getAnticheat();
        final String action = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ENGLISH);
        if ("reload".equals(action)) {
            if (!sender.isAuthorized("essence.anticheat.admin")) {
                throw new TranslatableException("noPerm", "essence.anticheat.admin");
            }
            anticheat.getHooks().refresh();
            sender.sendTl("anticheatReloaded");
            return;
        }
        if (!"status".equals(action) && !"hooks".equals(action)) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isAuthorized("essence.anticheat") && !sender.isAuthorized("essence.anticheat.admin")) {
            throw new TranslatableException("noPerm", "essence.anticheat");
        }
        final AntiCheatHooks hooks = anticheat.getHooks();
        sender.sendTl("anticheatStatusHeader", String.valueOf(hooks.hooked().size()));
        if (!hooks.isEnabled()) {
            sender.sendTl("anticheatHooksDisabled");
        }
        for (final AntiCheatHooks.Hook hook : hooks.hooks()) {
            if (hook.isHooked()) {
                sender.sendTl("anticheatHookHooked", hook.getName(),
                        hook.getVersion().isEmpty() ? "?" : hook.getVersion());
            } else {
                sender.sendTl("anticheatHookAbsent", hook.getName());
            }
        }
        sender.sendTl("anticheatStatusFrozen", String.valueOf(anticheat.frozenCount()));
        sender.sendTl("anticheatStatusVanished", String.valueOf(anticheat.vanishedCount()));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender,
                                                 final String commandLabel, final String[] args) {
        if (args.length == 1 && sender.isAuthorized("essence.anticheat")) {
            return sender.isAuthorized("essence.anticheat.admin")
                    ? Arrays.asList("status", "reload") : Collections.singletonList("status");
        }
        return Collections.emptyList();
    }
}
