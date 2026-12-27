package dev.essence.core.channels;

/**
 * One chat channel: the format lines wear, who may speak in it, and how fast they may speak.
 */
public final class Channel {

    private final String id;
    private final String format;
    private final String permission;
    private final long cooldownMillis;
    private final long repeatWindowMillis;
    private final boolean local;

    public Channel(final String id, final String format, final String permission, final long cooldownSeconds,
                   final long repeatWindowSeconds, final boolean local) {
        this.id = id;
        this.format = format;
        this.permission = permission;
        this.cooldownMillis = Math.max(0L, cooldownSeconds) * 1000L;
        this.repeatWindowMillis = Math.max(0L, repeatWindowSeconds) * 1000L;
        this.local = local;
    }

    public String getId() {
        return this.id;
    }

    public String getFormat() {
        return this.format;
    }

    public String getPermission() {
        return this.permission;
    }

    public long getCooldownMillis() {
        return this.cooldownMillis;
    }

    public long getRepeatWindowMillis() {
        return this.repeatWindowMillis;
    }

    public boolean isLocal() {
        return this.local;
    }
}
