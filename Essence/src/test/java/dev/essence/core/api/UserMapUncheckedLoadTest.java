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
package dev.essence.core.api;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceUserConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code IUserMap#getUser(UUID)} answers when the record behind the id cannot be built.
 *
 * <p>The map reads through a Guava {@code LoadingCache}, whose {@code get} carries a loader's checked failure out as
 * {@code ExecutionException} - what {@code getUser} catches - but a loader that fails <em>unchecked</em> leaves as
 * {@code UncheckedExecutionException}. That walks straight out of a method whose whole contract is "null when there is
 * no such user", on whatever thread asked: the economy API, the ranking's page, a command's target lookup. An account
 * whose file exists but whose record will not build is the case an operator meets, because the file is what the last
 * start announced.</p>
 */
public class UserMapUncheckedLoadTest {

    private static final String NPC = "unbuildableNpc";

    private ServerMock server;
    private Essence ess;
    private Recorder recorder;
    private Logger logger;

    /** Loads the plugin for the case, with the userdata folder every account goes into. */
    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            assertTrue(userdata.mkdirs(), "the userdata folder every account goes into could not be created: " + userdata);
        }
        this.recorder = new Recorder();
        // The plugin logs through its own provider, whose parent is the logger named after the plugin: attaching to
        // the parent catches what production code writes, whatever adapter the provider wraps.
        this.logger = Logger.getLogger(this.ess.getName());
        this.logger.addHandler(this.recorder);
    }

    /** Detaches the recorder and settles the work a save or a disconnect handed to the pool. */
    @AfterEach
    public void tearDown() {
        if (this.logger != null && this.recorder != null) {
            this.logger.removeHandler(this.recorder);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A record that cannot be built comes back as a missing user, with one WARNING naming it. */
    @Test
    public void aRecordThatCannotBeBuiltComesBackAsMissing() {
        final UUID id = accountId(NPC);
        final File file = accountFile(id);
        final EssenceUserConfiguration config = new EssenceUserConfiguration(NPC, id, file);
        assertTrue(Economy.createNPCFile(NPC, config),
            "the fixture did not create the account whose record this case asks for: " + file);

        User user = null;
        Throwable thrown = null;
        try {
            user = this.ess.getUser(id);
        } catch (final Throwable ex) {
            thrown = ex;
        }

        assertNull(user, "the lookup answered with a record instead of null for an id whose load fails, so the case is "
            + "not about a failure at all: " + user);
        assertNull(thrown, "the lookup threw " + thrown + " instead of answering null: LoadingCache#get carries an "
            + "unchecked loader failure out as UncheckedExecutionException while getUser catches only ExecutionException, "
            + "so every caller written for 'no such user' has a runtime exception thrown at it on whatever thread asked");
        assertEquals(1, this.recorder.naming(id).size(),
            "the failure was swallowed without exactly one WARNING naming " + id + " and its cause, and a contract that "
                + "answers null must not do it silently: every WARNING this case saw was " + this.recorder.all());
    }

    /**
     * A record is built from the file it has on a server that holds no world yet: the stub that stands in for an offline
     * player reads the server's first world in its constructor, and an empty list there turned a readable account file
     * into an unchecked exception for every door that asked for the record.
     *
     * <p>The builder door is asked directly because {@code getUser} answers null for a record it cannot build, and what
     * this case pins is the build itself rather than the answer a lookup gives when the build fails.</p>
     */
    @Test
    public void anNpcAccountRecordCanBeBuiltFromItsFile() {
        final UUID id = accountId(NPC);
        final File file = accountFile(id);
        final EssenceUserConfiguration config = new EssenceUserConfiguration(NPC, id, file);
        assertTrue(Economy.createNPCFile(NPC, config),
            "the fixture did not create the account whose record this case builds: " + file);

        User user = null;
        Throwable thrown = null;
        try {
            user = this.ess.getUsers().loadUncachedUser(id);
        } catch (final Throwable ex) {
            thrown = ex;
        }

        assertNull(thrown, "the builder threw " + describe(thrown) + " for an NPC account file the economy had just "
            + "written on a server that holds no world: the account is on disk and cannot be read, so every door that "
            + "asks for it is answered with an exception instead of a record, and the caller that only wanted a balance "
            + "has nowhere to go");
        assertNotNull(user, "the builder answered null for an NPC account this fixture wrote: " + file);
        assertTrue(user.isNPC(), "the record the builder answered is not the NPC account the file describes: name="
            + user.getName());
    }

    /** One line naming the throwable and the frames that raised it, because the report cuts a message at a newline. */
    private static String describe(final Throwable thrown) {
        if (thrown == null) {
            return "nothing";
        }
        final StringBuilder text = new StringBuilder();
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            text.append(current.toString()).append(" | ");
            final StackTraceElement[] frames = current.getStackTrace();
            final int shown = Math.min(frames.length, 16);
            for (int index = 0; index < shown; index++) {
                text.append(frames[index].toString()).append(" | ");
            }
        }
        return text.toString();
    }

    /** The name-based UUID the economy derives for an NPC account with this name. */
    private static UUID accountId(final String name) {
        return UUID.nameUUIDFromBytes(("NPC:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** Where the account with this UUID keeps its file. */
    private File accountFile(final UUID id) {
        return new File(new File(this.ess.getDataFolder(), "userdata"), id + ".yml");
    }

    /** Collects the WARNING lines the plugin logs while a case runs. */
    private static final class Recorder extends Handler {

        private final List<String> lines = new ArrayList<>();

        @Override
        public void publish(final LogRecord record) {
            if (record.getLevel() == Level.WARNING) {
                this.lines.add(record.getMessage());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        private List<String> naming(final UUID id) {
            final List<String> named = new ArrayList<>();
            for (final String line : this.lines) {
                if (line != null && line.contains(id.toString())) {
                    named.add(line);
                }
            }
            return named;
        }

        private List<String> all() {
            return this.lines;
        }
    }
}
