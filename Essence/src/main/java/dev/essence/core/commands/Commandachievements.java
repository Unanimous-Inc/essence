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
import java.util.UUID;

/** Lists a player's achievements with what is unlocked and what is still locked. */
public class Commandachievements extends EssenceCommand {

    public Commandachievements() {
        super("achievements");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Quests quests = ((Essence) this.ess).getQuests();
        if (args.length > 1) {
            throw new NotEnoughArgumentsException();
        }
        final User target;
        if (args.length == 1) {
            if (!sender.isAuthorized("essence.achievements.others")) {
                throw new TranslatableException("noPerm", "essence.achievements.others");
            }
            target = this.getPlayer(server, sender, args, 0);
        } else {
            if (!sender.isPlayer()) {
                throw new TranslatableException("consoleCannotUseCommand");
            }
            target = this.ess.getUser(sender.getPlayer());
        }
        final List<Quest> achievements = quests.achievements();
        if (achievements.isEmpty()) {
            sender.sendTl("achievementsNone");
            return;
        }
        final UUID id = target.getBase().getUniqueId();
        sender.sendTl("achievementsListHeader", target.getName());
        for (final Quest achievement : achievements) {
            if (quests.isCompleted(id, achievement.getId())) {
                sender.sendTl("achievementsListDone", achievement.getName());
            } else {
                sender.sendTl("achievementsListEntry", achievement.getName());
            }
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1 && sender.isAuthorized("essence.achievements.others")) {
            return new ArrayList<>(getPlayers(sender));
        }
        return Collections.emptyList();
    }
}
