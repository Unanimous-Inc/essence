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

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.utils.PrimaryThread;
import org.bukkit.ChatColor;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The {@code /essence metrics} tree: preview, status, enable, disable, rotate-id.
 */
public final class MetricsCommand extends EssenceTreeNode {

    @Override
    public String usageArguments() {
        return "[preview [--json]|status|enable|disable]";
    }

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.metrics");
    }

    private static final List<String> ACTIONS = Arrays.asList("preview", "status", "enable", "disable", "rotate-id");

    /** The file {@code preview --json} writes, beside the plugin's other data. */
    private static final String PREVIEW_FILE = "metrics-preview.json";

    public MetricsCommand() {
        super("metrics");
    }

    @Override
    protected void run(final dev.essence.core.CommandSource sender, final String commandLabel, final String[] args) {
        if (!sender.isAuthorized("essence.metrics")) {
            sender.sendMessage(ChatColor.RED + "You do not have permission to manage anonymous metrics.");
            return;
        }
        final MetricsWrapper metrics = ((Essence) this.ess).getMetrics();
        if (metrics == null) {
            sender.sendMessage(ChatColor.RED + "Metrics are not available yet.");
            return;
        }
        if (args.length == 0) {
            this.usage(sender);
            return;
        }
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        // One action is read, plus the --json word preview takes: every other word used to be dropped without a
        // word, so an operator who typed more saw the action run and no hint that the rest of the line was ignored.
        int read = 1;
        if (args.length > 1 && "preview".equals(action) && "--json".equalsIgnoreCase(args[1])) {
            read = 2;
        }
        if (args.length > read) {
            sender.sendTl("metricsOnlyOneAction", args[read], commandLabel, action);
            return;
        }
        if ("preview".equals(action)) {
            this.preview(sender, metrics, read == 2);
        } else if ("status".equals(action)) {
            this.status(sender, metrics);
        } else if ("enable".equals(action)) {
            metrics.setEnabled(true);
            sender.sendMessage(ChatColor.GREEN + "Anonymous metrics enabled. Some changes take effect after a restart.");
        } else if ("disable".equals(action)) {
            metrics.setEnabled(false);
            sender.sendMessage(ChatColor.GREEN + "Anonymous metrics disabled. bStats base data stops after a restart.");
        } else if ("rotate-id".equals(action)) {
            sender.sendMessage(ChatColor.YELLOW + "There is no install id to rotate: the optional self-hosted collector (Phase B) is not enabled.");
        } else {
            this.usage(sender);
        }
    }

    private void usage(final dev.essence.core.CommandSource sender) {
        sender.sendMessage(ChatColor.GOLD + "/essence metrics <preview|status|enable|disable|rotate-id>");
    }

    private void preview(final dev.essence.core.CommandSource sender, final MetricsWrapper metrics, final boolean json) {
        final Map<String, String> preview = metrics.preview();
        if (json) {
            final String body = toJson(preview);
            sender.sendMessage(body);
            final File file = new File(this.ess.getDataFolder(), PREVIEW_FILE);
            // The body is built here because the sender is reading it; the write is a diagnostic and the part that
            // must not spend the tick, so it goes to a worker and the answer comes back to the primary thread.
            this.ess.runTaskAsynchronously(() -> this.writePreview(sender, file, body));
            return;
        }
        sender.sendMessage(ChatColor.GOLD + "Anonymous metrics preview (" + preview.size() + " charts):");
        for (final Map.Entry<String, String> entry : preview.entrySet()) {
            sender.sendMessage(ChatColor.GRAY + entry.getKey() + ChatColor.WHITE + " = " + ChatColor.YELLOW + entry.getValue());
        }
    }

    private void status(final dev.essence.core.CommandSource sender, final MetricsWrapper metrics) {
        final boolean enabled = metrics.isEnabled();
        final long last = metrics.getLastSnapshotTime();
        // The bStats opt-out is a file read of plugins/bStats/config.yml, which is the same lag as the preview's
        // write. The four lines are sent from the primary thread as one task so the block stays together.
        this.ess.runTaskAsynchronously(() -> {
            final boolean optedOut = metrics.isBStatsGloballyDisabled();
            PrimaryThread.run(this.ess, () -> {
                sender.sendMessage(ChatColor.GOLD + "Anonymous metrics status:");
                sender.sendMessage(ChatColor.GRAY + "Enabled: " + ChatColor.WHITE + enabled);
                sender.sendMessage(ChatColor.GRAY + "bStats global opt-out: " + ChatColor.WHITE + optedOut);
                sender.sendMessage(ChatColor.GRAY + "Install id: " + ChatColor.WHITE
                        + "not configured (Phase B collector disabled)");
                sender.sendMessage(ChatColor.GRAY + "Last snapshot: " + ChatColor.WHITE
                        + (last == 0L ? "never" : new java.util.Date(last).toString()));
            });
        });
    }

    /**
     * Writes the preview file on a worker and answers the sender on the primary thread, whatever the write did.
     *
     * @param sender the sender waiting for the answer
     * @param file the file to write
     * @param body the preview JSON the sender was already shown
     */
    private void writePreview(final dev.essence.core.CommandSource sender, final File file, final String body) {
        String refusal = null;
        try {
            Files.write(file.toPath(), body.getBytes(StandardCharsets.UTF_8));
        } catch (final Exception refused) {
            // Answered on the primary thread below; nothing on this one is allowed to touch the sender.
            refusal = refused.getMessage();
        }
        final boolean written = refusal == null;
        PrimaryThread.run(this.ess, () -> sender.sendMessage(written
                ? ChatColor.GRAY + "Written to " + file.getPath()
                : ChatColor.RED + "Could not write metrics-preview.json."));
    }

    private static String toJson(final Map<String, String> values) {
        final StringBuilder builder = new StringBuilder("{");
        boolean first = true;
        for (final Map.Entry<String, String> entry : values.entrySet()) {
            if (!first) {
                builder.append(',');
            }
            builder.append('"').append(escape(entry.getKey())).append("\":\"")
                    .append(escape(entry.getValue())).append('"');
            first = false;
        }
        return builder.append('}').toString();
    }

    private static String escape(final String value) {
        final StringBuilder builder = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            final char character = value.charAt(i);
            if (character == '"' || character == '\\') {
                builder.append('\\');
            }
            if (character >= 0x20) {
                builder.append(character);
            }
        }
        return builder.toString();
    }

    @Override
    protected List<String> tabComplete(final User user, final String commandLabel, final String[] args) {
        if (args.length <= 1) {
            return new ArrayList<>(ACTIONS);
        }
        if (args.length == 2 && "preview".equalsIgnoreCase(args[0])) {
            return new ArrayList<>(java.util.Collections.singletonList("--json"));
        }
        return new ArrayList<>();
    }
}
