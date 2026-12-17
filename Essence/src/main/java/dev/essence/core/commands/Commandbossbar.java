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
import dev.essence.core.bossbar.BossBars;
import dev.essence.core.bossbar.BossBarText;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Creates, updates, removes and lists the persistent boss bars. */
public class Commandbossbar extends EssenceCommand {

    public Commandbossbar() {
        super("bossbar");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        if (!BossBars.isSupported()) {
            throw new TranslatableException("unsupportedFeature");
        }

        final BossBars bars = ((Essence) ess).getBossBars();
        final String action = args[0].toLowerCase(Locale.ENGLISH);

        if ("list".equals(action)) {
            final List<BossBars.Bar> entries = bars.list();
            if (entries.isEmpty()) {
                sender.sendTl("bossbarListEmpty");
                return;
            }
            sender.sendTl("bossbarList", entries.size());
            for (final BossBars.Bar bar : entries) {
                sender.sendTl("bossbarListEntry", bar.getId(), bar.getText());
            }
            return;
        }

        if ("remove".equals(action)) {
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            if (!bars.remove(args[1])) {
                throw new TranslatableException("bossbarUnknown", args[1]);
            }
            sender.sendTl("bossbarRemoved", args[1]);
            return;
        }

        if (!"set".equals(action) || args.length < 3) {
            throw new NotEnoughArgumentsException();
        }

        final String id = args[1];
        String gradient = null;
        String colour = null;
        String style = null;
        final List<String> words = new ArrayList<>();
        for (int i = 2; i < args.length; i++) {
            final String arg = args[i];
            if (("-g".equalsIgnoreCase(arg) || "-c".equalsIgnoreCase(arg) || "-s".equalsIgnoreCase(arg))
                    && i + 1 >= args.length) {
                // A flag with no value is a wrong-argument shape: taking the flag itself as text invents a bar
                // whose label is "-g".
                throw new NotEnoughArgumentsException();
            }
            if ("-g".equalsIgnoreCase(arg)) {
                gradient = args[++i];
            } else if ("-c".equalsIgnoreCase(arg)) {
                colour = args[++i];
            } else if ("-s".equalsIgnoreCase(arg)) {
                style = args[++i];
            } else {
                words.add(arg);
            }
        }
        if (words.isEmpty()) {
            throw new NotEnoughArgumentsException();
        }
        if (!BossBars.isStorableId(id)) {
            throw new TranslatableException("bossbarBadId", id);
        }

        final String text = String.join(" ", words);
        if (BossBarText.sanitize(text).trim().isEmpty()) {
            // reloadConfig() skips a definition with no text, so an empty bar would vanish
            // from the screen at the next reload; the text argument is missing in substance.
            throw new NotEnoughArgumentsException();
        }
        if (text.length() > BossBarText.MAX_LENGTH) {
            throw new TranslatableException("bossbarTooLong", BossBarText.MAX_LENGTH);
        }
        if (gradient != null && !gradient.isEmpty() && !BossBarText.isRainbow(gradient)
                && BossBarText.parseGradient(gradient) == null) {
            throw new TranslatableException("bossbarBadGradient", gradient, String.join(", ", BossBarText.presets()));
        }
        if (colour != null && !BossBars.isColour(colour)) {
            throw new TranslatableException("bossbarBadColour", colour, BossBars.colours());
        }
        if (style != null && !BossBars.isStyle(style)) {
            throw new TranslatableException("bossbarBadStyle", style, BossBars.styles());
        }

        // An update only changes what it names; everything else keeps its current value.
        final BossBars.Bar existing = bars.get(id);
        bars.set(id, text,
                gradient != null ? gradient : existing == null ? "" : existing.getGradient(),
                colour != null ? colour : existing == null ? BossBars.DEFAULT_COLOUR : existing.getColour(),
                style != null ? style : existing == null ? BossBars.DEFAULT_STYLE : existing.getStyle());
        sender.sendTl("bossbarSet", id);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return Arrays.asList("set", "remove", "list");
        }
        if (!"set".equalsIgnoreCase(args[0]) && !"remove".equalsIgnoreCase(args[0])) {
            return Collections.emptyList();
        }
        if ("remove".equalsIgnoreCase(args[0])) {
            return args.length == 2 ? barIds() : Collections.emptyList();
        }
        if (args.length >= 4) {
            final String previous = args[args.length - 2];
            if ("-g".equalsIgnoreCase(previous)) {
                final List<String> gradients = new ArrayList<>(BossBarText.presets());
                gradients.add("rainbow");
                return gradients;
            }
            if ("-c".equalsIgnoreCase(previous)) {
                return Arrays.asList("pink", "blue", "red", "green", "yellow", "purple", "white");
            }
            if ("-s".equalsIgnoreCase(previous)) {
                return Arrays.asList("solid", "segmented_6", "segmented_10", "segmented_12", "segmented_20");
            }
        }
        return args.length >= 3 ? Arrays.asList("-g", "-c", "-s") : Collections.emptyList();
    }

    private List<String> barIds() {
        final List<String> ids = new ArrayList<>();
        for (final BossBars.Bar bar : ((Essence) ess).getBossBars().list()) {
            ids.add(bar.getId());
        }
        return ids;
    }
}
