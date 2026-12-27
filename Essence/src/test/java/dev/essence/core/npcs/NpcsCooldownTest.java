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
package dev.essence.core.npcs;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins the per-NPC click cooldown and entity-type writes the NPC settings screen uses. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class NpcsCooldownTest {

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("npcworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void emptyTheFile() throws IOException {
        final File file = new File(this.ess.getDataFolder(), Npcs.FILE_NAME);
        Files.write(file.toPath(), "npcs: {}\n".getBytes(StandardCharsets.UTF_8));
        this.ess.getNpcs().reloadConfig();
    }

    @Test
    public void aPerNpcCooldownAndTypePersistAndFallBackToTheDefault() throws IOException {
        final Npcs npcs = this.ess.getNpcs();
        npcs.create("guide", this.world.getSpawnLocation(), "&eGuide");

        assertTrue(npcs.setCooldown("guide", 1500), "setting a per-NPC cooldown failed");
        assertTrue(npcs.setType("guide", "zombie"), "setting a spawnable entity type failed");
        npcs.reloadConfig();

        final Npc stored = npcs.get("guide");
        assertEquals(1500, stored.getCooldownMs(), "the per-NPC cooldown did not survive a reload");
        assertEquals(1500, npcs.cooldownMs(stored), "the effective cooldown did not use the NPC's own value");
        assertEquals("ZOMBIE", stored.getType(), "the entity type did not survive a reload");

        assertFalse(npcs.setType("guide", "NOT_A_TYPE"), "an unspawnable type was accepted");
        assertEquals("ZOMBIE", npcs.get("guide").getType(), "a refused type changed the stored type");

        assertTrue(npcs.setCooldown("guide", -1), "clearing the per-NPC cooldown failed");
        final Npc cleared = npcs.get("guide");
        assertEquals(-1, cleared.getCooldownMs(), "the cleared cooldown still carries a value");
        assertEquals(500, npcs.cooldownMs(cleared),
                "the cleared cooldown did not fall back to the shipped server default");
    }
}
