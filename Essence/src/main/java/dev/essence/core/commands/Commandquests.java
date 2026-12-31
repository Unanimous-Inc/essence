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
import dev.essence.core.User;
import dev.essence.core.quests.Quest;
import dev.essence.core.quests.Quests;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Opens the quest progress view, lists a player's quests, or clears a player's progress. */
public class Commandquests extends EssenceCommand {

    private static final Map<String, String> SUBCOMMANDS = subcommands(
            "reset", "<player>");

    public Commandquests() {
        super("quests");
    }

    @Override
    public Map<String, String> getSubcommands() {
        return SUBCOMMANDS;
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Quests quests = ((Essence) this.ess).getQuests();
        if (args.length == 0) {
            if (sender.isPlayer()) {
                ((Essence) this.ess).getMenus().openQuests(sender.getPlayer());
                return;
            }
            listQuests(sender, null, quests);
            return;
        }
        if ("reset".equalsIgnoreCase(args[0])) {
            if (!sender.isAuthorized("essence.quests.reset")) {
                throw new TranslatableException("noPerm", "essence.quests.reset");
            }
            if (args.length != 2) {
                throw new NotEnoughArgumentsException();
            }
            final User target = this.getPlayer(server, sender, args, 1);
            quests.reset(target.getBase().getUniqueId());
            sender.sendTl("questsResetDone", target.getName());
            if (target.getBase().isOnline()) {
                target.sendTl("questsResetTarget");
            }
            return;
        }
        if (args.length > 1) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isAuthorized("essence.quests.others")) {
            throw new TranslatableException("noPerm", "essence.quests.others");
        }
        listQuests(sender, this.getPlayer(server, sender, args, 0), quests);
    }

    private static void listQuests(final CommandSource sender, final User target, final Quests quests) {
        final List<Quest> definitions = quests.quests();
        if (definitions.isEmpty()) {
            sender.sendTl("questsNone");
            return;
        }
        if (target == null) {
            for (final Quest quest : definitions) {
                sender.sendTl("questsConsoleEntry", quest.getName(), quest.getObjective().key());
            }
            return;
        }
        final UUID id = target.getBase().getUniqueId();
        sender.sendTl("questsListHeader", target.getName());
        for (final Quest quest : definitions) {
            if (quests.isCompleted(id, quest.getId())) {
                sender.sendTl("questsListDone", quest.getName());
            } else {
                sender.sendTl("questsListEntry", quest.getName(), String.valueOf(quests.progress(id, quest)),
                        String.valueOf(quest.getAmount()));
            }
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            if (sender.isAuthorized("essence.quests.reset")) {
                options.add("reset");
            }
            if (sender.isAuthorized("essence.quests.others")) {
                options.addAll(getPlayers(sender));
            }
            return options;
        }
        if (args.length == 2 && "reset".equalsIgnoreCase(args[0]) && sender.isAuthorized("essence.quests.reset")) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }
}
