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
import dev.essence.core.commands.essence.MetricsCommand;
import dev.essence.core.metrics.MetricsWrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins {@code /essence metrics <action> <extra>}: one action is read, plus the {@code --json} flag {@code preview}
 * takes, and every other word used to be dropped without a word — the same silence {@code /essence menu} had.
 *
 * <p>Driven against the node rather than a live server: the refusal is one line of {@code MetricsCommand#run}, and a
 * mocked {@link Essence} keeps the class out of the suite's plugin-load budget.</p>
 */
public class MetricsNodeArgumentTest {

    /** The node's own gate. */
    private static final String NODE = "essence.metrics";

    private Essence ess;

    private MetricsWrapper metrics;

    private CommandSource sender;

    @BeforeEach
    public void setUp() {
        this.ess = mock(Essence.class);
        this.metrics = mock(MetricsWrapper.class);
        when(this.ess.getMetrics()).thenReturn(this.metrics);
        this.sender = mock(CommandSource.class);
        when(this.sender.isAuthorized(NODE)).thenReturn(true);
    }

    @Test
    public void aSecondArgumentIsNamedInsteadOfBeingIgnored() throws Exception {
        this.node().run(this.sender, "essence", new String[] {"status", "now"});

        verify(this.sender).sendTl(eq("metricsOnlyOneAction"), eq("now"), eq("essence"), eq("status"));
        verify(this.sender, never()).sendMessage(anyString());
    }

    @Test
    public void previewStillTakesItsJsonFlag() throws Exception {
        when(this.metrics.preview()).thenReturn(Collections.<String, String>emptyMap());

        this.node().run(this.sender, "essence", new String[] {"preview"});

        verify(this.sender, never()).sendTl(eq("metricsOnlyOneAction"), any(), any(), any());
        verify(this.sender).sendMessage(contains("0 charts"));
    }

    /** The node under its base type, so the tree's own {@code run} declarations are the ones this class reaches. */
    private EssenceTreeNode node() {
        final EssenceTreeNode node = new MetricsCommand();
        node.setEssence(this.ess);
        return node;
    }
}
