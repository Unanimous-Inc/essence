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
import dev.essence.core.blocklog.BlockEntry;
import dev.essence.core.blocklog.BlockLog;
import dev.essence.core.utils.DateUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Looks up block changes and rolls a player's recent changes back after a preview and confirmation. */
public class Commandblocklog extends EssenceCommand {

    private static final String BASE_NODE = "essence.blocklog";
    private static final String LOOKUP_NODE = "essence.blocklog.lookup";
    private static final String ROLLBACK_NODE = "essence.blocklog.rollback";

    public Commandblocklog() {
        super("blocklog");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args)
            throws Exception {
        if (!sender.isAuthorized(BASE_NODE)) {
            throw new TranslatableException("noPerm", BASE_NODE);
        }
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        final BlockLog log = ((Essence) this.ess).getBlockLog();
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        switch (action) {
            case "lookup":
                lookup(sender, log, args);
                return;
            case "rollback":
                rollback(sender, log, args);
                return;
            case "confirm":
                confirm(sender, log);
                return;
            case "cancel":
                cancel(sender, log);
                return;
            default:
                throw new NotEnoughArgumentsException();
        }
    }

    private void lookup(final CommandSource sender, final BlockLog log, final String[] args) throws Exception {
        if (!sender.isAuthorized(LOOKUP_NODE)) {
            throw new TranslatableException("noPerm", LOOKUP_NODE);
        }
        final String target = args.length >= 2 ? args[1] : null;
        final List<BlockEntry> entries = log.lookup(target, log.lookupLimit());
        if (entries.isEmpty()) {
            sender.sendTl("blocklogLookupEmpty", target == null ? "every player" : target);
            return;
        }
        sender.sendTl("blocklogLookupHeader", target == null ? "every player" : target, String.valueOf(entries.size()));
        for (final BlockEntry entry : entries) {
            sender.sendTl("blocklogLookupEntry", entry.getPlayerName(),
                    entry.isPlace() ? "placed" : "broke", entry.getBlock(),
                    String.valueOf(entry.getX()), String.valueOf(entry.getY()), String.valueOf(entry.getZ()),
                    entry.getWorld(), DateUtil.formatDateDiff(entry.getTime()));
        }
    }

    private void rollback(final CommandSource sender, final BlockLog log, final String[] args) throws Exception {
        requireRollback(sender);
        if (args.length < 3) {
            throw new NotEnoughArgumentsException();
        }
        final long minutes;
        try {
            minutes = Long.parseLong(args[2]);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("blocklogBadMinutes", args[2]);
        }
        if (minutes <= 0L) {
            throw new TranslatableException("blocklogBadMinutes", args[2]);
        }
        final BlockLog.PendingRollback plan = log.prepareRollback(key(sender), args[1], minutes);
        if (plan == null) {
            sender.sendTl("blocklogRollbackNone", args[1], String.valueOf(minutes));
            return;
        }
        sender.sendTl("blocklogRollbackPreview", args[1], String.valueOf(plan.breaks()),
                String.valueOf(plan.places()), String.valueOf(minutes), String.valueOf(log.confirmSeconds()));
    }

    private void confirm(final CommandSource sender, final BlockLog log) throws Exception {
        requireRollback(sender);
        final BlockLog.PendingRollback plan = log.takePending(key(sender));
        if (plan == null) {
            throw new TranslatableException("blocklogNothingPending");
        }
        if (plan.isExpired(System.currentTimeMillis())) {
            throw new TranslatableException("blocklogRollbackExpired");
        }
        final BlockLog.RollbackResult result = log.apply(plan);
        sender.sendTl("blocklogRollbackApplied", plan.getTargetName(), String.valueOf(result.getRestored()),
                String.valueOf(result.getRemoved()), String.valueOf(result.getSkipped()));
    }

    private void cancel(final CommandSource sender, final BlockLog log) throws Exception {
        requireRollback(sender);
        if (!log.cancelPending(key(sender))) {
            throw new TranslatableException("blocklogNothingPending");
        }
        sender.sendTl("blocklogRollbackCancelled");
    }

    private static void requireRollback(final CommandSource sender) throws TranslatableException {
        if (!sender.isAuthorized(ROLLBACK_NODE)) {
            throw new TranslatableException("noPerm", ROLLBACK_NODE);
        }
    }

    private static UUID key(final CommandSource sender) {
        return sender.isPlayer() ? sender.getPlayer().getUniqueId() : new UUID(0L, 0L);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel,
            final String[] args) {
        if (args.length == 1) {
            final List<String> actions = new ArrayList<>();
            if (sender.isAuthorized(LOOKUP_NODE)) {
                actions.add("lookup");
            }
            if (sender.isAuthorized(ROLLBACK_NODE)) {
                actions.add("rollback");
                actions.add("confirm");
                actions.add("cancel");
            }
            return actions;
        }
        if (args.length == 2 && "lookup".equalsIgnoreCase(args[0]) && sender.isAuthorized(LOOKUP_NODE)) {
            return getPlayers(sender);
        }
        if (args.length == 2 && "rollback".equalsIgnoreCase(args[0]) && sender.isAuthorized(ROLLBACK_NODE)) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }
}
