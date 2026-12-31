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

import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.legacy.api.IEssence;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Reloads the plugin's configuration files one file at a time, from a candidate that was parsed and validated first.
 *
 * <p>The read and the swap are separated on purpose. Every file is parsed and validated on the thread that asked for
 * the reload, and only the accepted candidates are swapped, one tick later, on the server thread. A file that does not
 * parse is never swapped, so the running configuration keeps the values of its last good load and the reload says
 * which file, which line and what the parser expected. A file that does parse but holds an entry the reader cannot use
 * is refused by the same rule the reader applies, for the same reason: a reload must not put the plugin on values it
 * would never have written.</p>
 */
public final class ConfigReloadService {
    private final IEssence ess;
    private final Map<String, ReloadTarget<?>> targets = new LinkedHashMap<>();
    /**
     * The last outcome per file, so a screen can say what state a file is in without reading it again. Registration
     * counts as a load: a file untouched since the plugin started is clean.
     */
    private final Map<String, ReloadResult> lastResults = new LinkedHashMap<>();
    /** When each file's configuration was last applied, which is what "changed since the last reload" is measured from. */
    private final Map<String, Long> lastApplied = new LinkedHashMap<>();
    /**
     * Each file's own rules, checked against a candidate before anything is written. A file with none cannot be
     * checked ahead of a write, which is the one thing an editor must not do without.
     */
    private final Map<String, CandidateCheck> checks = new LinkedHashMap<>();
    /** Runs after the accepted swaps of a reload, for work that must see every file in its new state. */
    private Consumer<List<ReloadResult>> afterApply = results -> { };

    /**
     * One store's rules for a candidate tree, so an edit can be refused before the file it would change is touched.
     */
    @FunctionalInterface
    public interface CandidateCheck {

        /**
         * The problems that make a candidate unusable, in the store's own words.
         *
         * @param candidate the tree a write would produce
         * @return the problems, empty when the store would accept it
         */
        List<ConfigProblem> check(CommentedConfigurationNode candidate);
    }

    public ConfigReloadService(final IEssence ess) {
        this.ess = ess;
    }

    /**
     * Registers one file's reader and applier. A later registration under the same id replaces the earlier one.
     *
     * @param id the name an admin types after {@code /essence reload}
     * @param reader parses and validates the file into a candidate
     * @param applier swaps a validated candidate and reports what moved
     * @param <C> the candidate type
     */
    public <C> void register(final String id, final ReloadTarget.Reader<C> reader,
                             final ReloadTarget.Applier<C> applier) {
        this.targets.put(id, new SimpleTarget<>(id, reader, applier));
        this.lastApplied.put(id, Long.valueOf(System.currentTimeMillis()));
    }

    /**
     * Registers one file with the rules its store would apply to a value before that value reaches the disk, so an
     * editor can refuse an edit without writing it and undoing it.
     *
     * @param id the name an admin types after {@code /essence reload}
     * @param reader parses and validates the file into a candidate
     * @param applier swaps a validated candidate and reports what moved
     * @param check the store's own rules for a candidate tree
     * @param <C> the candidate type
     */
    public <C> void register(final String id, final ReloadTarget.Reader<C> reader,
                             final ReloadTarget.Applier<C> applier, final CandidateCheck check) {
        this.register(id, reader, applier);
        this.checks.put(id, check);
    }

    /**
     * Whether this file's store can judge a value before it is written, which is what makes an edit safe to offer.
     *
     * @param id the name an admin types after {@code /essence reload}
     * @return true when a candidate can be checked ahead of a write
     */
    public boolean canInspect(final String id) {
        return this.checks.containsKey(id);
    }

    /**
     * Runs one file's store rules over a candidate tree, touching neither the file nor the running configuration.
     *
     * @param id the name an admin types after {@code /essence reload}
     * @param candidate the tree a write would produce
     * @return the problems the store would refuse, empty when it would accept it
     */
    public List<ConfigProblem> inspect(final String id, final CommentedConfigurationNode candidate) {
        final CandidateCheck check = this.checks.get(id);
        if (check == null) {
            return java.util.Collections.emptyList();
        }
        return check.check(candidate);
    }

    /**
     * The last outcome of one file's reload, for a screen that reports the file's state rather than reloading it.
     *
     * @param id the name after {@code /essence reload}
     * @return the last result, or null when nothing has reloaded that file since it was registered
     */
    public ReloadResult lastResult(final String id) {
        return this.lastResults.get(id);
    }

    /**
     * When one file's configuration was last applied. A file whose bytes changed after this was written is a file the
     * plugin is not serving as the disk has it.
     *
     * @param id the name after {@code /essence reload}
     * @return the time in milliseconds, or 0 when the file is not registered
     */
    public long lastAppliedAt(final String id) {
        final Long applied = this.lastApplied.get(id);
        return applied == null ? 0L : applied.longValue();
    }

    /**
     * The ids the reload accepts, in registration order.
     *
     * @return the ids, unmodifiable
     */
    public List<String> ids() {
        return Collections.unmodifiableList(new ArrayList<>(this.targets.keySet()));
    }

    /**
     * Returns whether a file of this name can be reloaded.
     *
     * @param id the name after {@code /essence reload}
     * @return true when the file is registered
     */
    public boolean knows(final String id) {
        return this.targets.containsKey(id);
    }

    /**
     * Registers the work run after a reload has swapped its accepted files.
     *
     * @param action the action to run on the server thread after the swaps, with the results of every file
     */
    public void afterApply(final Consumer<List<ReloadResult>> action) {
        this.afterApply = action == null ? results -> { } : action;
    }

    /**
     * Parses and validates the named files now, applies the accepted ones on the next tick, and then hands back one
     * result per name in the order asked for.
     *
     * @param ids the files to reload
     * @param then what to do with the results, on the tick the swaps ran or at once when nothing was accepted
     */
    public void reload(final Collection<String> ids, final Consumer<List<ReloadResult>> then) {
        final List<ReloadResult> results = new ArrayList<>();
        final List<PendingSwap<?>> swaps = new ArrayList<>();
        for (final String id : ids) {
            final ReloadTarget<?> target = this.targets.get(id);
            if (target == null) {
                results.add(ReloadResult.unknown(id));
                continue;
            }
            this.accept(target, results, swaps);
        }
        if (swaps.isEmpty()) {
            then.accept(results);
            return;
        }
        // One tick, one swap: the read and the validation have already happened, so the server thread only assigns
        // state that has been through the checks, and no handler that is mid-read this tick sees a half-swapped store.
        this.ess.scheduleSyncDelayedTask(() -> {
            for (final PendingSwap<?> swap : swaps) {
                this.swap(swap);
            }
            this.afterApply.accept(results);
            then.accept(results);
        }, 1L);
    }

    /**
     * Parses and validates one file without swapping it, so a caller that has just written an edit can refuse it
     * before the plugin serves it.
     *
     * @param id the file to check
     * @throws ConfigCandidateException when the file is refused, naming file, line and expectation
     */
    public void verify(final String id) throws ConfigCandidateException {
        final ReloadTarget<?> target = this.targets.get(id);
        if (target == null) {
            throw new IllegalArgumentException("no reload target is named " + id);
        }
        this.read(target);
    }

    private <C> void read(final ReloadTarget<C> target) throws ConfigCandidateException {
        target.read();
    }

    private <C> void accept(final ReloadTarget<C> target, final List<ReloadResult> results,
                            final List<PendingSwap<?>> swaps) {
        try {
            final C candidate = target.read();
            final ReloadResult result = ReloadResult.queued(target.id());
            results.add(result);
            swaps.add(new PendingSwap<>(target, candidate, result));
        } catch (final ConfigCandidateException refused) {
            final ReloadResult result = ReloadResult.refused(target.id(), refused.problems());
            this.lastResults.put(target.id(), result);
            results.add(result);
        } catch (final RuntimeException defect) {
            // A reader that throws where it should report a problem is a defect in the store, not a bad file: it is
            // reported as one file's failure instead of escaping the command that asked for the reload.
            final ReloadResult result = ReloadResult.defective(target.id(), defect);
            this.lastResults.put(target.id(), result);
            results.add(result);
        }
    }

    private <C> void swap(final PendingSwap<C> swap) {
        try {
            swap.result.applied(swap.target.apply(swap.candidate));
            this.lastApplied.put(swap.target.id(), Long.valueOf(System.currentTimeMillis()));
        } catch (final RuntimeException defect) {
            swap.result.failed(defect);
        }
        this.lastResults.put(swap.target.id(), swap.result);
    }

    /** One accepted candidate waiting for the tick that swaps it. */
    private static final class PendingSwap<C> {
        private final ReloadTarget<C> target;
        private final C candidate;
        private final ReloadResult result;

        private PendingSwap(final ReloadTarget<C> target, final C candidate, final ReloadResult result) {
            this.target = target;
            this.candidate = candidate;
            this.result = result;
        }
    }
}
