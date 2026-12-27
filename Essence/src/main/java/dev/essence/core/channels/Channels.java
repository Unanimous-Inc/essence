package dev.essence.core.channels;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigurateUtil;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The chat channels read from {@code chat.channels}: which channel each player speaks in, and the pacing state
 * that decides whether a line may be sent.
 */
public final class Channels {

    private final Essence ess;
    private final Map<UUID, String> selected = new HashMap<>();
    private final Map<UUID, Long> lastSpoke = new HashMap<>();
    private final Map<UUID, String> lastWords = new HashMap<>();
    private final Map<UUID, Long> lastWordsAt = new HashMap<>();

    public Channels(final Essence ess) {
        this.ess = ess;
    }

    public Map<String, Channel> all() {
        final Map<String, Channel> channels = new LinkedHashMap<>();
        final CommentedConfigurationNode section = ((Settings) this.ess.getSettings()).getConfig().getSection("chat.channels");
        if (section == null) {
            return channels;
        }
        for (final Map.Entry<String, CommentedConfigurationNode> entry : ConfigurateUtil.getMap(section).entrySet()) {
            final String id = entry.getKey().toLowerCase(Locale.ENGLISH);
            final CommentedConfigurationNode node = entry.getValue();
            channels.put(id, new Channel(id,
                    node.node("format").getString("&7[{CHANNEL}]&r {DISPLAYNAME}&7:&r {MESSAGE}"),
                    node.node("permission").getString(""),
                    node.node("cooldown-seconds").getLong(0L),
                    node.node("repeat-window-seconds").getLong(0L),
                    node.node("local").getBoolean(false)));
        }
        return channels;
    }

    public Channel get(final String id) {
        return this.all().get(id.toLowerCase(Locale.ENGLISH));
    }

    public String getSelected(final UUID uuid) {
        final String id = this.selected.get(uuid);
        return id == null ? "global" : id;
    }

    public Channel selectedChannel(final UUID uuid) {
        return this.get(this.getSelected(uuid));
    }

    public void select(final UUID uuid, final String id) {
        this.selected.put(uuid, id.toLowerCase(Locale.ENGLISH));
    }

    public List<String> names() {
        return new ArrayList<>(this.all().keySet());
    }

    public long remainingCooldown(final UUID uuid, final Channel channel, final long now) {
        final Long last = this.lastSpoke.get(uuid);
        if (last == null || channel.getCooldownMillis() <= 0L) {
            return 0L;
        }
        final long elapsed = now - last;
        return elapsed >= channel.getCooldownMillis() ? 0L : channel.getCooldownMillis() - elapsed;
    }

    public boolean repeatsWords(final UUID uuid, final String message, final Channel channel, final long now) {
        if (channel.getRepeatWindowMillis() <= 0L) {
            return false;
        }
        final String previous = this.lastWords.get(uuid);
        final Long at = this.lastWordsAt.get(uuid);
        if (previous == null || at == null) {
            return false;
        }
        return previous.equals(message) && now - at <= channel.getRepeatWindowMillis();
    }

    public void record(final UUID uuid, final String message, final long now) {
        this.lastSpoke.put(uuid, now);
        this.lastWords.put(uuid, message);
        this.lastWordsAt.put(uuid, now);
    }
}
