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
import dev.essence.core.crates.CrateDefinition;
import dev.essence.core.crates.Crates;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.block.Block;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lists crates, previews their loot, issues crate keys and binds the block a player is looking at. */
public class Commandcrates extends EssenceCommand {

    private static final Map<String, String> SUBCOMMANDS = subcommands(
            "preview", "<crate>",
            "give", "<player> <crate> [amount]",
            "set", "<crate>",
            "remove", "");
    private static final List<String> AMOUNTS = Arrays.asList("1", "8", "16", "32", "64");

    public Commandcrates() {
        super("crates");
    }

    @Override
    public Map<String, String> getSubcommands() {
        return SUBCOMMANDS;
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Crates crates = ((Essence) this.ess).getCrates();
        if (args.length == 0) {
            if (crates.all().isEmpty()) {
                sender.sendTl("cratesNone");
            } else {
                sender.sendTl("cratesList", String.join(", ", crates.all().keySet()));
            }
            return;
        }
        final String sub = args[0].toLowerCase(Locale.ENGLISH);
        if ("preview".equals(sub)) {
            preview(sender, crates, args);
            return;
        }
        if ("give".equals(sub)) {
            give(server, sender, crates, args);
            return;
        }
        if ("set".equals(sub)) {
            set(sender, crates, args);
            return;
        }
        if ("remove".equals(sub)) {
            remove(sender, crates, args);
            return;
        }
        throw new NotEnoughArgumentsException();
    }

    private static void preview(final CommandSource sender, final Crates crates, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.crates.preview")) {
            throw new TranslatableException("noPerm", "essence.crates.preview");
        }
        if (args.length != 2) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final CrateDefinition crate = crates.get(args[1]);
        if (crate == null) {
            throw new TranslatableException("cratesUnknown", args[1]);
        }
        crates.openPreview(sender.getPlayer(), crate);
    }

    private void give(final Server server, final CommandSource sender, final Crates crates, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.crates.give")) {
            throw new TranslatableException("noPerm", "essence.crates.give");
        }
        if (args.length < 3 || args.length > 4) {
            throw new NotEnoughArgumentsException();
        }
        final User target = getPlayer(server, sender, args, 1);
        final CrateDefinition crate = crates.get(args[2]);
        if (crate == null) {
            throw new TranslatableException("cratesUnknown", args[2]);
        }
        final int max = crates.maxGiveAmount();
        int amount = 1;
        if (args.length == 4) {
            try {
                amount = Integer.parseInt(args[3]);
            } catch (final NumberFormatException notANumber) {
                throw new TranslatableException("cratesGiveAmountInvalid", max);
            }
        }
        if (amount < 1 || amount > max) {
            throw new TranslatableException("cratesGiveAmountInvalid", max);
        }
        crates.giveKeys(target.getBase(), crate, amount);
        sender.sendTl("cratesGiven", target.getName(), crate.display(), amount);
        target.sendTl("cratesReceived", crate.display(), amount);
    }

    private static void set(final CommandSource sender, final Crates crates, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.crates.set")) {
            throw new TranslatableException("noPerm", "essence.crates.set");
        }
        if (args.length != 2) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final CrateDefinition crate = crates.get(args[1]);
        if (crate == null) {
            throw new TranslatableException("cratesUnknown", args[1]);
        }
        final Block target = lookedAtBlock(sender);
        if (target == null) {
            throw new TranslatableException("cratesNoTargetBlock");
        }
        crates.bindBlock(crate.getId(), target.getLocation());
        sender.sendTl("cratesBlockBound", crate.display());
    }

    private static void remove(final CommandSource sender, final Crates crates, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.crates.set")) {
            throw new TranslatableException("noPerm", "essence.crates.set");
        }
        if (args.length != 1) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final Block target = lookedAtBlock(sender);
        if (target == null) {
            throw new TranslatableException("cratesNoTargetBlock");
        }
        final String removed = crates.unbindBlock(target.getLocation());
        if (removed == null) {
            throw new TranslatableException("cratesBlockNotCrate");
        }
        final CrateDefinition crate = crates.get(removed);
        sender.sendTl("cratesBlockRemoved", crate == null ? removed : crate.display());
    }

    private static Block lookedAtBlock(final CommandSource sender) {
        final Block target = sender.getPlayer().getTargetBlockExact(6);
        if (target == null || target.getType() == Material.AIR) {
            return null;
        }
        return target;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        final Crates crates = ((Essence) this.ess).getCrates();
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            if (sender.isAuthorized("essence.crates.preview")) {
                options.add("preview");
            }
            if (sender.isAuthorized("essence.crates.give")) {
                options.add("give");
            }
            if (sender.isAuthorized("essence.crates.set")) {
                options.add("set");
                options.add("remove");
            }
            return options;
        }
        final String sub = args[0].toLowerCase(Locale.ENGLISH);
        if (args.length == 2) {
            if ("give".equals(sub)) {
                return sender.isAuthorized("essence.crates.give") ? getPlayers(sender) : Collections.emptyList();
            }
            if ("preview".equals(sub)) {
                return sender.isAuthorized("essence.crates.preview")
                        ? new ArrayList<>(crates.all().keySet()) : Collections.emptyList();
            }
            if ("set".equals(sub)) {
                return sender.isAuthorized("essence.crates.set")
                        ? new ArrayList<>(crates.all().keySet()) : Collections.emptyList();
            }
            return Collections.emptyList();
        }
        if ("give".equals(sub) && sender.isAuthorized("essence.crates.give")) {
            if (args.length == 3) {
                return new ArrayList<>(crates.all().keySet());
            }
            if (args.length == 4) {
                return AMOUNTS;
            }
        }
        return Collections.emptyList();
    }
}
