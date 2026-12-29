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
import dev.essence.core.punishments.PunishmentEntry;
import dev.essence.core.punishments.PunishmentMenu;
import dev.essence.core.punishments.PunishmentTemplate;
import dev.essence.core.punishments.PunishmentType;
import dev.essence.core.punishments.Punishments;
import dev.essence.core.utils.DateUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.BanList;
import org.bukkit.Server;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Prints a player's punishment history, opens it as a screen, and manages and applies punishment templates. */
public class Commandpunishments extends EssenceCommand {

    private static final String VIEW_SELF_NODE = "essence.punishments.view";
    private static final String VIEW_OTHERS_NODE = "essence.punishments.view.others";
    private static final String VIEW_ALL_NODE = "essence.punishments.view.all";
    private static final String ADMIN_NODE = "essence.punishments.admin";
    private static final List<String> ACTIONS = Arrays.asList("menu", "template");

    public Commandpunishments() {
        super("punishments");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        final Essence ess = (Essence) this.ess;
        requireAuth(sender, VIEW_SELF_NODE);
        if (args.length >= 1 && "template".equalsIgnoreCase(args[0])) {
            templates(ess, server, sender, args);
            return;
        }
        if (args.length >= 1 && "menu".equalsIgnoreCase(args[0])) {
            final Player viewer = requirePlayer(sender, commandLabel);
            final Target target = args.length >= 2 ? resolve(ess, sender, args[1]) : self(sender);
            viewer.openInventory(PunishmentMenu.build(ess, viewer, target.name,
                    visible(ess, sender, target.uuid), 0).getInventory());
            return;
        }
        final Target target = args.length >= 1 ? resolve(ess, sender, args[0]) : self(sender);
        final List<PunishmentEntry> entries = ess.getPunishments().history(target.uuid);
        if (entries.isEmpty()) {
            sender.sendTl("punishmentsNone", target.name);
            return;
        }
        final List<PunishmentEntry> shown = visible(ess, sender, target.uuid);
        sender.sendTl("punishmentsHistoryHeader", target.name, shown.size());
        for (final PunishmentEntry entry : shown) {
            sender.sendTl("punishmentsEntry", entry.getId(), entry.getType().name(),
                    entry.getStaffName().isEmpty() ? "-" : entry.getStaffName(),
                    DateUtil.formatDateDiff(entry.getAt()), entry.getReason().isEmpty() ? "-" : entry.getReason());
        }
        final int hidden = entries.size() - shown.size();
        if (hidden > 0) {
            sender.sendTl("punishmentsHiddenCount", hidden);
        }
    }

    private void templates(final Essence ess, final Server server, final CommandSource sender, final String[] args)
            throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final Punishments store = ess.getPunishments();
        final String action = args[1].toLowerCase(Locale.ENGLISH);

        if ("list".equals(action)) {
            if (store.templates().isEmpty()) {
                sender.sendTl("punishmentsTemplateNone");
                return;
            }
            sender.sendTl("punishmentsTemplateList", String.join(", ", store.templates().keySet()));
            return;
        }

        requireAuth(sender, ADMIN_NODE);

        if ("add".equals(action)) {
            if (args.length < 5) {
                throw new NotEnoughArgumentsException();
            }
            final String name = args[2].toLowerCase(Locale.ENGLISH);
            final PunishmentType type = PunishmentType.parse(args[3]);
            if (type == null) {
                throw new TranslatableException("punishmentsTypeUnknown", args[3]);
            }
            final long seconds = durationSeconds(args[4]);
            final String reason = String.join(" ", Arrays.copyOfRange(args, 5, args.length));
            try {
                store.addTemplate(new PunishmentTemplate(name, type, reason, seconds));
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("punishmentsWriteRefused", refused.getMessage());
            }
            sender.sendTl("punishmentsTemplateAdded", name, type.name());
            return;
        }

        if ("remove".equals(action)) {
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final String name = args[2].toLowerCase(Locale.ENGLISH);
            final boolean removed;
            try {
                removed = store.removeTemplate(name);
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("punishmentsWriteRefused", refused.getMessage());
            }
            if (!removed) {
                throw new TranslatableException("punishmentsTemplateMissing", name);
            }
            sender.sendTl("punishmentsTemplateRemoved", name);
            return;
        }

        if ("apply".equals(action)) {
            if (args.length < 4) {
                throw new NotEnoughArgumentsException();
            }
            final String name = args[2].toLowerCase(Locale.ENGLISH);
            final PunishmentTemplate template = store.template(name);
            if (template == null) {
                throw new TranslatableException("punishmentsTemplateMissing", name);
            }
            final User target = getPlayer(server, args, 3, true, true);
            if (store.confirmApply() && (args.length < 5 || !"confirm".equalsIgnoreCase(args[4]))) {
                throw new TranslatableException("punishmentsConfirmNeeded", target.getName(), name);
            }
            apply(ess, sender, template, target);
            sender.sendTl("punishmentsTemplateApplied", name, target.getName());
            return;
        }

        throw new NotEnoughArgumentsException();
    }

    private void apply(final Essence ess, final CommandSource sender, final PunishmentTemplate template,
                       final User target) throws TranslatableException {
        final long until = template.getDurationSeconds() <= 0L ? 0L
                : System.currentTimeMillis() + template.getDurationSeconds() * 1000L;
        final String staffName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : dev.essence.core.Console.NAME;
        final UUID staff = sender.isPlayer() ? sender.getPlayer().getUniqueId() : null;
        final String reason = template.getReason();
        final Player online = target.getBase().isOnline() ? target.getBase() : null;
        switch (template.getType()) {
            case BAN:
            case TEMP_BAN:
                ess.getServer().getBanList(BanList.Type.NAME).addBan(target.getName(),
                        reason.isEmpty() ? null : reason, until == 0L ? null : new Date(until), staffName);
                if (online != null) {
                    online.kickPlayer(reason.isEmpty() ? dev.essence.core.I18n.tlLiteral("defaultBanReason") : reason);
                }
                break;
            case KICK:
                if (online == null) {
                    throw new TranslatableException("punishmentsTargetOffline", target.getName());
                }
                online.kickPlayer(reason);
                break;
            case MUTE:
            case TEMP_MUTE:
                try {
                    target.setMuteState(true, reason.isEmpty() ? null : reason, until);
                } catch (final IllegalStateException refused) {
                    throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
                }
                break;
            case WARN:
                try {
                    ess.getWarnings().add(target.getName(), staffName, reason);
                } catch (final IllegalStateException refused) {
                    throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
                }
                break;
            default:
                throw new TranslatableException("punishmentsTemplateUnsupported", template.getName(),
                        template.getType().name());
        }
        ess.getPunishments().recordQuietly(template.getType(), staff, staffName, target.getBase().getUniqueId(),
                target.getName(), reason, until);
    }

    private List<PunishmentEntry> visible(final Essence ess, final CommandSource sender, final UUID target) {
        final boolean seesAll = sender.isAuthorized(VIEW_ALL_NODE);
        final UUID viewer = sender.isPlayer() ? sender.getPlayer().getUniqueId() : null;
        final List<PunishmentEntry> shown = new ArrayList<>();
        for (final PunishmentEntry entry : ess.getPunishments().history(target)) {
            if (entry.isVisibleTo(viewer, seesAll)) {
                shown.add(entry);
            }
        }
        return shown;
    }

    private Target resolve(final Essence ess, final CommandSource sender, final String name)
            throws TranslatableException {
        if (!sender.isAuthorized(VIEW_OTHERS_NODE)) {
            throw new TranslatableException("noPerm", VIEW_OTHERS_NODE);
        }
        final User user = ess.getOfflineUser(name);
        if (user == null) {
            throw new TranslatableException("punishmentsTargetMissing", name);
        }
        return new Target(user.getBase().getUniqueId(), user.getName());
    }

    private static Target self(final CommandSource sender) throws TranslatableException {
        if (!sender.isPlayer()) {
            throw new TranslatableException("onlyPlayers", "punishments");
        }
        return new Target(sender.getPlayer().getUniqueId(), sender.getPlayer().getName());
    }

    private static long durationSeconds(final String raw) throws TranslatableException {
        if ("-".equals(raw) || "0".equals(raw)) {
            return 0L;
        }
        try {
            final long seconds = Long.parseLong(raw);
            if (seconds < 0L) {
                throw new TranslatableException("punishmentsBadDuration", raw);
            }
            return seconds;
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("punishmentsBadDuration", raw);
        }
    }

    private void requireAuth(final CommandSource sender, final String node) throws TranslatableException {
        if (!sender.isAuthorized(node)) {
            throw new TranslatableException("noPerm", node);
        }
    }

    private Player requirePlayer(final CommandSource sender, final String commandLabel) throws TranslatableException {
        if (!sender.isPlayer()) {
            throw new TranslatableException("onlyPlayers", commandLabel);
        }
        return sender.getPlayer();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender,
                                                 final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>(ACTIONS);
            options.addAll(getPlayers(sender));
            return options;
        }
        if (args.length == 2 && "template".equalsIgnoreCase(args[0])) {
            return Arrays.asList("list", "add", "remove", "apply");
        }
        if (args.length == 3 && "template".equalsIgnoreCase(args[0])
                && ("remove".equalsIgnoreCase(args[1]) || "apply".equalsIgnoreCase(args[1]))) {
            final Essence ess = (Essence) this.ess;
            return ess.getPunishments() == null ? new ArrayList<String>()
                    : new ArrayList<>(ess.getPunishments().templates().keySet());
        }
        if (args.length == 4 && "template".equalsIgnoreCase(args[0]) && "apply".equalsIgnoreCase(args[1])) {
            return getPlayers(sender);
        }
        return new ArrayList<>();
    }

    private static final class Target {

        private final UUID uuid;
        private final String name;

        Target(final UUID uuid, final String name) {
            this.uuid = uuid;
            this.name = name == null ? "" : name;
        }
    }
}
