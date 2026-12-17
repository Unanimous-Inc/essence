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
package dev.essence.core.config.reload;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;

import java.io.File;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * Reloads the configuration files an operator opted into when they change on disk.
 *
 * <p>Nothing is watched unless {@code config.yml} names the files in {@code watched-config-files}, and the shipped
 * value is an empty list: a server that never asked for this never starts a thread, a watch or a task. A file named
 * there is reloaded through the same parse-validate-and-swap path {@code /essence reload <file>} uses, so a half-written
 * edit is refused by the same rule and leaves the running values untouched, and an accepted edit reports the same
 * counts the command reports. Refusals and reloads go to the console as one line each; nothing is said per event.</p>
 *
 * <p>A burst of writes is one reload: a file has to stay quiet for {@link #DEBOUNCE_MILLIS} before it is read, so an
 * editor's write-then-rename, a {@code git checkout} or a save that lands in several steps never reloads a file the
 * operator is still writing. A rename counts as a change to the file that replaced the old one, because that is how
 * most editors save.</p>
 *
 * <p>The watch itself is a JDK {@link WatchService} on the plugin data folder, never a dependency, and it never writes:
 * the only paths it can see are the ones the reload already reads. The folders the plugin writes on its own behalf,
 * such as the per-player userdata behind {@code homes}, are refused rather than watched, because a watcher pointed at
 * them would reload on the plugin's own writes instead of on an operator's edit.</p>
 */
public final class ConfigWatcher {

    /** How long one file has to stay quiet before its change is reloaded, so a multi-step save is one reload. */
    public static final long DEBOUNCE_MILLIS = 2000L;

    /** How often, in ticks, the files that changed are asked whether they have settled. */
    private static final long POLL_TICKS = 10L;

    /**
     * The reloadable names the plugin writes itself in the ordinary course of a session. Watching one of them would
     * turn the plugin's own writes into reloads, so they are refused by name rather than silently watched.
     */
    private static final Set<String> SELF_WRITTEN = new LinkedHashSet<>(Arrays.asList("homes"));

    /** What one settled file's change does. The default reloads it through the reload service. */
    public interface Reloader {
        /**
         * Reloads one file.
         *
         * @param id the name {@code /essence reload} takes
         */
        void reload(String id);
    }

    private final Essence ess;
    private final Reloader reloader;
    /**
     * When each watched file last changed, keyed by its reload name. A change during a burst moves the time out, which
     * is what makes the debounce wait for the last write rather than the first. Guarded by itself: the watch thread
     * records into it and the server thread takes settled entries out of it.
     */
    private final Map<String, Long> changedAt = new LinkedHashMap<>();
    private volatile List<Watched> watched = Collections.emptyList();
    private WatchService service;
    private Thread thread;
    private int pollTask = -1;
    private volatile boolean running;

    /**
     * Watches through the reload service and reports to the console, which is what the plugin itself uses.
     *
     * @param ess the plugin whose files are watched
     */
    public ConfigWatcher(final Essence ess) {
        this(ess, id -> {
            final ConfigReloadService reload = ess.getConfigReload();
            reload.reload(Collections.singletonList(id),
                    results -> ReloadReport.send(new CommandSource(ess, ess.getServer().getConsoleSender()),
                            results, reload.ids()));
        });
    }

    /**
     * Watches through the given action, which is how a test drives the debounce without waiting for a file to change.
     *
     * @param ess the plugin whose files are watched
     * @param reloader what one settled change does
     */
    public ConfigWatcher(final Essence ess, final Reloader reloader) {
        this.ess = ess;
        this.reloader = reloader;
    }

    /**
     * Starts watching the named files, replacing whatever was watched before.
     *
     * <p>Called again with the same list it replaces the watch instead of adding to it, so a plugin reload never ends
     * up with two threads and two tasks watching the same file. A name no file has, or a file the plugin writes
     * itself, is refused with one console line naming it and the files that could be watched; nothing else about the
     * list is affected.</p>
     *
     * @param ids the names to watch, as {@code /essence reload} takes them
     * @return true when at least one file is watched, so a caller can tell "off" from "started"
     */
    public boolean start(final Collection<String> ids) {
        this.stop();
        final File data = this.ess.getDataFolder();
        final List<String> known = this.ess.getConfigReload().ids();
        final List<Watched> accepted = new ArrayList<>();
        final Set<Path> folders = new LinkedHashSet<>();
        final Set<String> seen = new LinkedHashSet<>();
        final List<String> unknown = new ArrayList<>();
        final List<String> selfWritten = new ArrayList<>();
        folders.add(data.toPath());
        for (final String named : ids) {
            final String id = named == null ? "" : named.trim();
            if (id.isEmpty() || !seen.add(id)) {
                continue;
            }
            if (SELF_WRITTEN.contains(id.toLowerCase(Locale.ROOT))) {
                selfWritten.add(id);
                continue;
            }
            if (!this.ess.getConfigReload().knows(id)) {
                unknown.add(id);
                continue;
            }
            // The files this reload accepts are named with their extension, so a name without one is a folder:
            // 'warps' and 'messages' hold a file per entry, and a change inside one of them is a change to that store.
            final Path path = new File(data, id).toPath();
            final boolean directory = !id.contains(".");
            if (directory && path.toFile().isDirectory()) {
                folders.add(path);
            }
            accepted.add(new Watched(id, path, directory));
        }
        this.refuse(unknown, selfWritten, known);
        if (accepted.isEmpty()) {
            return false;
        }
        try {
            final WatchService opened = FileSystems.getDefault().newWatchService();
            for (final Path folder : folders) {
                folder.register(opened, StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE);
            }
            this.service = opened;
        } catch (final IOException | RuntimeException unopenable) {
            this.ess.getLogger().log(Level.WARNING,
                    "the config watcher could not start, so an edited file is only reloaded when an admin asks", unopenable);
            return false;
        }
        this.watched = Collections.unmodifiableList(accepted);
        this.running = true;
        final WatchService watching = this.service;
        this.thread = new Thread(() -> this.loop(watching), "Essence config watcher");
        this.thread.setDaemon(true);
        this.thread.start();
        this.pollTask = this.ess.scheduleSyncRepeatingTask(() -> this.drain(System.currentTimeMillis()),
                POLL_TICKS, POLL_TICKS);
        return true;
    }

    /**
     * Stops watching: the task, the thread and the watch service are all released, so a disabled plugin leaves nothing
     * running and a later start begins from nothing.
     */
    public void stop() {
        this.running = false;
        if (this.pollTask != -1) {
            this.ess.getServer().getScheduler().cancelTask(this.pollTask);
            this.pollTask = -1;
        }
        final WatchService open = this.service;
        this.service = null;
        if (open != null) {
            try {
                open.close();
            } catch (final IOException closing) {
                // Closing the service is the stop; a failure here still leaves the thread and the task released.
                this.ess.getLogger().log(Level.FINE, "the config watcher's watch service did not close cleanly", closing);
            }
        }
        final Thread reading = this.thread;
        this.thread = null;
        if (reading != null) {
            reading.interrupt();
        }
        this.watched = Collections.emptyList();
        synchronized (this.changedAt) {
            this.changedAt.clear();
        }
    }

    /**
     * Returns whether files are being watched right now.
     *
     * @return true while a watch, a thread and a poll task are in place
     */
    public boolean isRunning() {
        return this.running;
    }

    /**
     * The files being watched, in the order they were asked for.
     *
     * @return the reload names, unmodifiable
     */
    public List<String> watching() {
        final List<String> ids = new ArrayList<>();
        for (final Watched file : this.watched) {
            ids.add(file.id);
        }
        return Collections.unmodifiableList(ids);
    }

    /**
     * Records that one file changed at a given time.
     *
     * <p>A change moves the file's deadline out instead of stacking a second reload, which is why the last write of a
     * burst decides when the reload runs: nothing is read while an operator is still saving.</p>
     *
     * @param id the file's reload name
     * @param at when the change was seen, in milliseconds
     */
    public void event(final String id, final long at) {
        synchronized (this.changedAt) {
            final Long previous = this.changedAt.get(id);
            if (previous == null || previous.longValue() < at) {
                this.changedAt.put(id, Long.valueOf(at));
            }
        }
    }

    /**
     * Reloads every file that has been quiet for the debounce, and returns which ones it asked for.
     *
     * <p>The snapshots are taken out of the record before the reloads run, so a file that changes again while it is
     * being read is enrolled for a later reload rather than reloaded twice for the same burst.</p>
     *
     * @param now the current time in milliseconds, taken once for the whole pass
     * @return the reload names this pass handled, in the order they changed; empty when nothing has settled
     */
    public List<String> drain(final long now) {
        final List<String> settled = new ArrayList<>();
        synchronized (this.changedAt) {
            final Iterator<Map.Entry<String, Long>> entries = this.changedAt.entrySet().iterator();
            while (entries.hasNext()) {
                final Map.Entry<String, Long> entry = entries.next();
                if (now - entry.getValue().longValue() >= DEBOUNCE_MILLIS) {
                    settled.add(entry.getKey());
                    entries.remove();
                }
            }
        }
        for (final String id : settled) {
            this.reload(id);
        }
        return settled;
    }

    /** Reads the watch until the service is closed, recording every change to a file this watcher owns. */
    private void loop(final WatchService watching) {
        while (this.running) {
            final WatchKey key;
            try {
                key = watching.take();
            } catch (final InterruptedException stopped) {
                // Stop interrupts the thread after it has closed the service, so this is the way out as well.
                Thread.currentThread().interrupt();
                return;
            } catch (final ClosedWatchServiceException stopped) {
                return;
            }
            final Object watchable = key.watchable();
            final Path folder = watchable instanceof Path ? (Path) watchable : null;
            final long now = System.currentTimeMillis();
            boolean overflow = false;
            for (final WatchEvent<?> event : key.pollEvents()) {
                if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                    // The events were dropped rather than the files left alone, so every watched file is re-read
                    // instead of one edit being missed for good.
                    overflow = true;
                    continue;
                }
                final Object context = event.context();
                if (folder == null || !(context instanceof Path)) {
                    continue;
                }
                final Path changed = folder.resolve((Path) context);
                for (final Watched file : this.watched) {
                    if (file.owns(changed)) {
                        this.event(file.id, now);
                    }
                }
            }
            if (overflow) {
                for (final Watched file : this.watched) {
                    this.event(file.id, now);
                }
            }
            key.reset();
        }
    }

    /** Reloads one settled file, never letting its failure escape into the scheduler task that asked for it. */
    private void reload(final String id) {
        try {
            this.reloader.reload(id);
        } catch (final RuntimeException defect) {
            // The poll task belongs to the scheduler: a watcher that throws here would take the server's task with it,
            // and the file would then never be watched again.
            this.ess.getLogger().log(Level.WARNING, "reloading " + id + " after a change on disk threw", defect);
        }
    }

    /** Says once per refused name why it is not watched. */
    private void refuse(final List<String> unknown, final List<String> selfWritten, final List<String> known) {
        if (unknown.isEmpty() && selfWritten.isEmpty()) {
            return;
        }
        final CommandSource console = new CommandSource(this.ess, this.ess.getServer().getConsoleSender());
        for (final String id : unknown) {
            console.sendTl("reloadWatchUnknownFile", id, String.join(", ", known));
        }
        for (final String id : selfWritten) {
            console.sendTl("reloadWatchUnsupported", id);
        }
    }

    /** One file or folder this watcher owns, and the rule that says a change on disk is a change to it. */
    private static final class Watched {
        private final String id;
        private final Path path;
        private final boolean directory;

        private Watched(final String id, final Path path, final boolean directory) {
            this.id = id;
            this.path = path;
            this.directory = directory;
        }

        /** Whether a changed path is this file, or a file inside this folder. */
        private boolean owns(final Path changed) {
            return this.directory ? this.path.equals(changed.getParent()) : this.path.equals(changed);
        }
    }
}
