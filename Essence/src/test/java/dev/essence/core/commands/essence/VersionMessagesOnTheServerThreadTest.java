package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.adventure.ComponentHolder;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.updatecheck.UpdateChecker;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence version} sends the update-check lines on the server thread.
 *
 * <p>The fetch is HTTP and belongs on a worker; the lines it produces are written to the sender's connection and
 * belong to the primary thread. The command hands the whole loop to {@code runTaskAsynchronously}, so every line of an
 * update notice is delivered from whichever pool thread ran the check — the same defect {@code /seen <ip>} had, in the
 * one command every admin runs to answer "am I up to date".</p>
 *
 * <p>Two things keep the case off the network. The checker itself is built here, because {@code Essence} only builds
 * one when it is not in test mode, and {@code /essence version} dereferences it on the worker — with the field null the
 * loop throws before it sends anything and the case would see no line at all. Update checking is then switched off on
 * the live settings node, which makes that checker answer with exactly one line and no request. The only thing left to
 * observe is the thread that sends that line.</p>
 */
public class VersionMessagesOnTheServerThreadTest {

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** Every update line the command sends comes from the server thread, not from the thread that produced it. */
    @Test
    public void theUpdateLinesAreSentOnTheServerThread() throws Throwable {
        final String serverThread = Thread.currentThread().getName();

        // The flag is set on the live node rather than in the file: writing the file and reloading it hands the
        // running settings whatever the file holds, and the case would then be observing the reload instead of the
        // command.
        final Settings settings = (Settings) this.ess.getSettings();
        final boolean wasEnabled = settings.isUpdateCheckEnabled();
        final Field checkerField = Essence.class.getDeclaredField("updateChecker");
        checkerField.setAccessible(true);
        final Object previousChecker = checkerField.get(this.ess);
        try {
            checkerField.set(this.ess, new UpdateChecker(this.ess));
            settings.getConfig().setProperty("update-check", false);
            assertFalse(settings.isUpdateCheckEnabled(), "the case could not put update checking off, so the command "
                    + "would fetch over the network and the line it sends would be the fetch's own outcome");
            assertNotNull(this.ess.getUpdateChecker(), "the command dereferences the checker on its worker, so a null "
                    + "here would throw before it sent anything and this case would observe nothing");

            final RecordingSource source = new RecordingSource(this.ess, this.server.getConsoleSender(), serverThread);
            final VersionCommand command = new VersionCommand();
            final Field essenceField = EssenceTreeNode.class.getDeclaredField("ess");
            essenceField.setAccessible(true);
            essenceField.set(command, this.ess);
            command.run(source, "version", new String[0]);

            TestTeardown.awaitState(this.server, "the version command to send its update line",
                    () -> source.count("component") >= 1);

            assertTrue(source.count("component") >= 1,
                    "the version command sent no update line at all, so this case has nothing to observe: every reply "
                            + "it sent was " + source.everything());
            assertTrue(source.offThread().isEmpty(),
                    "the version command sent " + source.offThread() + " from a thread other than the server thread '"
                            + serverThread + "': the fetch is what needs a worker, and an update line is written to "
                            + "the sender's connection, so it has to come back to the thread that owns it. Every reply "
                            + "it sent was " + source.everything());
        } finally {
            settings.getConfig().setProperty("update-check", wasEnabled);
            checkerField.set(this.ess, previousChecker);
        }
    }

    /**
     * A source that records what was said and by which thread, without delivering it anywhere.
     */
    private static final class RecordingSource extends CommandSource {

        private final List<String> everything = Collections.synchronizedList(new ArrayList<>());
        private final List<String> offThread = Collections.synchronizedList(new ArrayList<>());
        private final String serverThread;

        RecordingSource(final Essence ess, final CommandSender base, final String serverThread) {
            super(ess, base);
            this.serverThread = serverThread;
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.record(tlKey);
        }

        @Override
        public void sendComponent(final ComponentHolder component) {
            this.record("component");
        }

        private void record(final String key) {
            this.everything.add(key);
            if (!this.serverThread.equals(Thread.currentThread().getName())) {
                this.offThread.add(key + " on " + Thread.currentThread().getName());
            }
        }

        private long count(final String key) {
            return this.everything.stream().filter(key::equals).count();
        }

        private List<String> everything() {
            return this.everything;
        }

        private List<String> offThread() {
            return this.offThread;
        }
    }
}
