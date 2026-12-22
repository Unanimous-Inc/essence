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
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockito.ArgumentCaptor;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins that {@code /essence metrics preview --json} writes its file off the thread that dispatched the command.
 *
 * <p>The command runs inside the server's tick, so a {@code Files.write} there makes every player wait for the disk.
 * The case pins the hand-off rather than a timing: the write must be given to {@code Essence#runTaskAsynchronously},
 * the file must carry the body the sender was shown, and the answer must still reach the sender. Nothing here asserts
 * a duration, because a duration on a loaded runner says nothing.
 *
 * <p>Driven against a mocked {@link Essence}, the shape {@code MetricsNodeArgumentTest} already uses, so this case
 * costs the suite no plugin load. The scheduler is stubbed to run what it is given, so the deferred answer arrives
 * without a tick loop.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MetricsPreviewWritesOffThreadTest {

    private ServerMock server;


    /** The node's own gate. */
    private static final String NODE = "essence.metrics";

    /** The file the preview writes, beside the plugin's other data. */
    private static final String PREVIEW_FILE = "metrics-preview.json";

    @TempDir
    private Path dataFolder;

    /** {@code Bukkit.isPrimaryThread} needs a server to answer, and the seam the command uses asks it. */
    @BeforeAll
    public void loadServer() {
        this.server = MockBukkit.mock();
    }

    @AfterAll
    public void unloadServer() {
        MockBukkit.unmock();
    }

    @Test
    public void thePreviewFileIsWrittenOffTheThreadThatDispatchedIt() throws Exception {
        assertTrue(this.server != null, "no server mock, so the primary-thread seam cannot answer");
        final Essence ess = mock(Essence.class);
        final MetricsWrapper metrics = mock(MetricsWrapper.class);
        final CommandSource sender = mock(CommandSource.class);
        final BukkitScheduler scheduler = mock(BukkitScheduler.class);
        final List<Runnable> handedOff = new ArrayList<>();

        when(ess.getMetrics()).thenReturn(metrics);
        when(ess.getDataFolder()).thenReturn(this.dataFolder.toFile());
        when(ess.getScheduler()).thenReturn(scheduler);
        when(sender.isAuthorized(NODE)).thenReturn(true);
        when(metrics.preview()).thenReturn(Collections.singletonMap("charts.players", "3"));
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            handedOff.add(invocation.getArgument(0, Runnable.class));
            return (BukkitTask) null;
        });
        when(scheduler.runTask(any(), any(Runnable.class))).thenAnswer(invocation -> {
            invocation.getArgument(1, Runnable.class).run();
            return (BukkitTask) null;
        });

        final EssenceTreeNode node = new MetricsCommand();
        node.setEssence(ess);
        node.run(sender, "essence", new String[] {"preview", "--json"});

        final File written = new File(this.dataFolder.toFile(), PREVIEW_FILE);
        assertTrue(handedOff.size() == 1,
            "/essence metrics preview --json wrote its file on the thread that dispatched the command: the write is"
                + " reached from MetricsCommand#preview, which the tick calls, so every player waits for the disk"
                + " while the sender's own preview is written. It must be handed to"
                + " Essence#runTaskAsynchronously. Handed off: " + handedOff.size() + " tasks.");

        handedOff.get(0).run();
        assertTrue(written.isFile(), "the handed-off write never produced " + written);
        final ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(sender, atLeastOnce()).sendMessage(sent.capture());
        final String body = sent.getAllValues().stream().filter(message -> message.startsWith("{"))
            .findFirst().orElseThrow(() -> new AssertionError("the sender was never shown the preview JSON: "
                + sent.getAllValues()));
        assertEquals(body, new String(Files.readAllBytes(written.toPath()), StandardCharsets.UTF_8),
            "the file does not carry the preview the sender was shown, so the worker wrote something other than the"
                + " body the command built");
    }
}
