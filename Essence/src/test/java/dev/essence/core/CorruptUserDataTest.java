package dev.essence.core;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import dev.essence.core.config.EssenceConfiguration;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A userdata file that parses as YAML but does not map onto {@link dev.essence.core.config.holders.UserConfigHolder}
 * has to cost that one player their saved data, never their access to the plugin: the file is moved
 * aside for an admin to recover by hand and the player continues on defaults.
 *
 * <p>The plugin is loaded once for the class, like {@code StorageTest}: a MockBukkit load per test
 * costs more memory than the CI worker has. The corrupt bytes are written over the file the join
 * flow just saved, after that save has settled, and the user is dropped from the cache so the next
 * lookup parses the file from disk exactly as a login does.</p>
 */
public class CorruptUserDataTest {
    private static final String CORRUPT_YAML = "last-account-name: corruptPlayer\nmoney: lots\nhomes: 5\n";

    private static Essence ess;
    private static ServerMock server;
    private static Logger logger;
    private static Handler handler;
    private static final List<LogRecord> records = new ArrayList<>();

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        logger = Logger.getLogger("Essence");
        handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        handler.setLevel(Level.ALL);
        logger.addHandler(handler);
    }

    @AfterAll
    public static void tearDown() {
        logger.removeHandler(handler);
        MockBukkit.unmock();
    }

    @Test
    public void corruptUserFileIsKeptAsideAndThePlayerLoadsWithDefaults() throws IOException {
        final PlayerMock player = server.addPlayer("corruptPlayer");
        ess.getUser(player);
        final File file = userFile(player);
        awaitSettled(file);

        Files.write(file.toPath(), CORRUPT_YAML.getBytes(StandardCharsets.UTF_8));
        records.clear();

        ess.getUsers().invalidate(player.getUniqueId());
        final User user = ess.getUser(player);

        assertNotNull(user, "the corrupt file has to leave the player with a user object");
        assertEquals(0, user.getMoney().compareTo(ess.getSettings().getStartingBalance()),
                "an unreadable balance has to fall back to the starting balance");
        assertTrue(user.getHomes().isEmpty(), "an unreadable homes section has to read as no homes");

        final List<File> corrupt = corruptFiles(player);
        assertEquals(1, corrupt.size(), "the unreadable file has to be kept under exactly one .corrupt name");
        assertEquals(CORRUPT_YAML, read(corrupt.get(0)),
                "the unreadable bytes have to survive verbatim so an admin can recover the balance by hand");

        final LogRecord warning = findWarning(file.getName());
        assertNotNull(warning, "a corrupt user file has to be reported in the log, got: " + messages());
        assertTrue(warning.getMessage().contains(corrupt.get(0).getName()),
                "the warning has to name the file the data was moved to, got: " + warning.getMessage());

        ess.getUsers().invalidate(player.getUniqueId());
        assertNotNull(ess.getUser(player), "the player has to keep loading after the file was moved aside");
        assertEquals(1, corruptFiles(player).size(), "the recovered player must not keep producing .corrupt copies");
    }

    private static LogRecord findWarning(final String fileName) {
        for (final LogRecord record : records) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()
                    && record.getMessage() != null
                    && record.getMessage().contains(fileName)) {
                return record;
            }
        }
        return null;
    }

    private static String messages() {
        final StringBuilder builder = new StringBuilder();
        for (final LogRecord record : records) {
            builder.append('[').append(record.getLevel()).append("] ").append(record.getMessage()).append('\n');
        }
        return builder.toString();
    }

    private static File userFile(final PlayerMock player) {
        return new File(new File(ess.getDataFolder(), "userdata"), player.getUniqueId() + ".yml");
    }

    private static List<File> corruptFiles(final PlayerMock player) {
        final List<File> found = new ArrayList<>();
        final File[] files = new File(ess.getDataFolder(), "userdata").listFiles();
        if (files != null) {
            final String prefix = player.getUniqueId() + ".yml.corrupt.";
            for (final File file : files) {
                if (file.getName().startsWith(prefix)) {
                    found.add(file);
                }
            }
        }
        return found;
    }

    /**
     * The join flow ends a paused save transaction on an asynchronous scheduler thread, so the file
     * can still change just after the player is added. Wait until it has stopped changing.
     */
    private static void awaitSettled(final File file) {
        final long deadline = System.currentTimeMillis() + 5000L;
        String last = null;
        long stableSince = 0L;
        while (System.currentTimeMillis() < deadline) {
            final String current = read(file);
            if (current != null && current.equals(last)) {
                if (stableSince == 0L) {
                    stableSince = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - stableSince >= 100L) {
                    return;
                }
            } else {
                stableSince = 0L;
            }
            last = current;
            try {
                Thread.sleep(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static String read(final File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /** THROWAWAY DIAGNOSTIC (ESSE-147), never for merge: the old wait returns with the save still pending. */
    @Test
    public void diagnosticTheOldWaitReturnsWithNothingOnDisk() {
        final PlayerMock player = server.addPlayer("diagSilentWait");
        final User user = ess.getUser(player);
        final File file = userFile(player);
        server.getScheduler().runTaskAsynchronously(ess, () -> user.setMoney(BigDecimal.TEN, false));

        awaitSettled(file);

        assertTrue(file.isFile(), "the wait returned and no record was on disk: it spent its bound and said nothing. "
            + "Looked for: " + file);
    }

    /** THROWAWAY DIAGNOSTIC (ESSE-147), never for merge: the same save, waited for by ticking and idling. */
    @Test
    public void diagnosticTickingAndIdlingPutsTheSaveOnDisk() throws Exception {
        final PlayerMock player = server.addPlayer("diagHonestWait");
        final User user = ess.getUser(player);
        final File file = userFile(player);
        server.getScheduler().runTaskAsynchronously(ess, () -> user.setMoney(BigDecimal.TEN, false));

        final long deadline = System.currentTimeMillis() + 10000L;
        while (!file.isFile() && System.currentTimeMillis() < deadline) {
            EssenceConfiguration.flushPendingWrites();
            server.getScheduler().performTicks(1L);
            Thread.sleep(20L);
        }

        assertTrue(file.isFile(), "the waited-for save never reached the disk: " + file);
    }
}
