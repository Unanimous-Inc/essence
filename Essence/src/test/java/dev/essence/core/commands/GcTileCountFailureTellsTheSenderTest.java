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
import dev.essence.core.ProviderFactory;
import dev.essence.core.TestTeardown;
import dev.essence.legacy.provider.Provider;
import dev.essence.legacy.provider.TileEntityProvider;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /gc} tells the sender when the tile-entity count for a world cannot be read.
 *
 * <p>The per-world count catches a {@code ClassCastException} from the tile-entity provider, logs it, and then
 * sends the {@code gcWorld} line with whatever the loop had counted so far: the sender reads a tiles figure that is
 * not a count of the world and no line says the count failed.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class GcTileCountFailureTellsTheSenderTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandgc command;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("gcTileWorld");
        this.world.loadChunk(0, 0);
        this.command = new Commandgc();
        this.command.setEssence(this.ess);
        this.installThrowingTileEntityProvider();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.drainConsole();
    }

    @Test
    public void aTileCountThatCouldNotBeReadIsReportedNamingTheWorld() throws Exception {
        this.command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "gc", new String[0]);

        final String said = this.drainConsole();
        assertTrue(said.contains("\"gcTileWorld\""),
                "the /gc output carried no line for the world whose tile count throws, so this case cannot show what"
                        + " the failure says: [" + said + "]");
        assertTrue(said.contains("Could not count the tile entities in world"),
                "the tile count for gcTileWorld threw and the sender was told nothing, so the gcWorld line reads as a"
                        + " real count: [" + said + "]");
        assertTrue(said.indexOf("Could not count the tile entities in world") > said.indexOf("\"gcTileWorld\""),
                "the failure line must come after the gcWorld line it qualifies: [" + said + "]");
    }

    private void installThrowingTileEntityProvider() {
        try {
            final Field field = ProviderFactory.class.getDeclaredField("providers");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            final Map<Class<? extends Provider>, Provider> providers =
                    (Map<Class<? extends Provider>, Provider>) field.get(this.ess.getProviders());
            providers.put(TileEntityProvider.class, new ThrowingTileEntityProvider());
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("ProviderFactory no longer keeps its selected providers in a providers map, so "
                    + "the tile-entity count cannot be made to throw under MockBukkit", ex);
        }
    }

    private String drainConsole() {
        final StringBuilder said = new StringBuilder();
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) this.server.getConsoleSender();
        String next = console.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = console.nextMessage();
        }
        return said.toString();
    }

    /** A tile-entity provider whose count fails the way a corrupt or mismatched chunk does. */
    private static final class ThrowingTileEntityProvider implements TileEntityProvider {
        @Override
        public BlockState[] getTileEntities(final Chunk chunk) {
            throw new ClassCastException("chunk data is not readable");
        }
    }
}
