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
package dev.essence.core;

import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A refused write leaves the file it refused on disk, whole and parseable.
 *
 * <p>Every store with its own file - {@code kits.yml}, the worth index and {@code jails.yml} - writes through
 * {@link EssenceConfiguration#writeNow()}, and none of them is a per-player file that can be rebuilt from a holder.
 * The claim this case pins is the one the serve-before-write units rest on: the write is all or nothing at the file
 * level, so a refusal the store reports is a refusal that left the previous contents alone rather than a file that was
 * truncated and then abandoned.</p>
 *
 * <p>The loader is shared. {@code EssenceConfiguration} builds a stock {@code YamlConfigurationLoader}
 * (Configurate 4.2.0, the version the build resolves), whose sink is {@code AtomicFiles.atomicWriterFactory}: it writes
 * a sibling temporary path and moves it onto the real file with {@code ATOMIC_MOVE} and {@code REPLACE_EXISTING}. One
 * case here stands for all three stores, because they all go through that loader and none of them has its own writer.
 * The obstruction is the parent directory rather than the file, because the refusal has to happen while the loader is
 * creating its temporary file - which is exactly the moment a truncating writer would already have emptied the real
 * one.</p>
 */
public class EssenceConfigurationWriteRefusalTest {
    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @Test
    public void aRefusedWriteLeavesTheFileItRefusedIntact() throws Exception {
        final File dir = new File(ess.getDataFolder(), "refused-write");
        assertTrue(dir.mkdirs() || dir.isDirectory(), "could not make " + dir + " for the case");
        final File file = new File(dir, "kits.yml");
        final EssenceConfiguration config = new EssenceConfiguration(file, "/kits.yml");
        config.load();
        config.setProperty("kits.starter.delay", 0);
        config.writeNow();
        final byte[] written = Files.readAllBytes(file.toPath());
        assertTrue(written.length > 0, "the first write left " + file + " empty");

        final Path parent = dir.toPath();
        assertTrue(dir.setWritable(false), "could not make " + dir + " unwritable, so the case cannot refuse");
        try {
            config.setProperty("kits.second.delay", 0);
            assertThrows(ConfigurateException.class, config::writeNow,
                    "the loader reported success writing into a directory it could not create a file in");
        } finally {
            dir.setWritable(true);
        }

        assertArrayEquals(written, Files.readAllBytes(file.toPath()),
                "the file the write refused was changed: a refusal left " + file
                        + " different from what the last successful write put there");
    }
}
