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
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Zombie;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the skin an NPC can wear: {@code /npc skin} stores the player it names and clears it again, a texture stored
 * in {@code npcs.yml} survives an edit of the definition, and an NPC whose skin the server cannot render still
 * spawns as its own entity type instead of vanishing.
 *
 * <p>One plugin load for the class, because a plugin startup is the binding constraint of the suite; each case
 * writes the {@code npcs.yml} it needs and the fixture removes the file afterwards.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class NpcSkinTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("npcskinworld");
        this.ess.getNpcs().setSkinLookup(name -> null);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        for (final Entity entity : new ArrayList<>(this.world.getEntities())) {
            if (entity.getScoreboardTags().contains(Npcs.TAG)) {
                entity.remove();
            }
        }
        try {
            Files.deleteIfExists(npcsFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear npcs.yml for the next case", ex);
        }
        this.ess.reload();
    }

    @Test
    public void theSkinCommandStoresThePlayerWhoseSkinTheNpcWears() {
        writeNpcs("npcs:\n"
                + "  guide:\n"
                + "    world: npcskinworld\n"
                + "    x: 0.5\n"
                + "    y: 64.0\n"
                + "    z: 0.5\n"
                + "    name: '&6Guide'\n"
                + "    type: VILLAGER\n");
        this.ess.reload();
        final PlayerMock builder = adminAt(2.5D, 2.5D);
        Essence.TESTING = false;
        try {
            dispatch(builder, "npc skin guide Steve");
            assertTrue(readNpcFile().contains("Steve"),
                    "/npc skin did not write the player name into npcs.yml, the file reads: " + readNpcFile());
            assertTrue(said(builder, "Steve"),
                    "/npc skin did not tell the sender whose skin the npc now wears");

            dispatch(builder, "npc skin guide none");
            assertFalse(readNpcFile().contains("Steve"),
                    "/npc skin none left the player name in npcs.yml, the file reads: " + readNpcFile());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aStoredTextureSurvivesAnEditOfTheDefinition() {
        writeNpcs("npcs:\n"
                + "  guide:\n"
                + "    world: npcskinworld\n"
                + "    x: 0.5\n"
                + "    y: 64.0\n"
                + "    z: 0.5\n"
                + "    name: '&6Guide'\n"
                + "    type: VILLAGER\n"
                + "    skin: Notch\n"
                + "    skin-value: dGV4dHVyZQ==\n"
                + "    skin-signature: c2lnbmF0dXJl\n");
        this.ess.reload();
        final PlayerMock builder = adminAt(2.5D, 2.5D);
        Essence.TESTING = false;
        try {
            dispatch(builder, "npc rename guide Shop keeper");
            final String file = readNpcFile();
            assertTrue(file.contains("dGV4dHVyZQ=="),
                    "renaming the npc dropped the stored skin texture, the file reads: " + file);
            assertTrue(file.contains("c2lnbmF0dXJl"),
                    "renaming the npc dropped the stored skin signature, the file reads: " + file);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSkinnedNpcStandsAsItsEntityTypeWhenNoPlayerEntityCanBeBuilt() {
        writeNpcs("npcs:\n"
                + "  guard:\n"
                + "    world: npcskinworld\n"
                + "    x: 4.5\n"
                + "    y: 64.0\n"
                + "    z: 4.5\n"
                + "    name: '&cGuard'\n"
                + "    type: ZOMBIE\n"
                + "    skin: Notch\n"
                + "    skin-value: dGV4dHVyZQ==\n"
                + "    skin-signature: c2lnbmF0dXJl\n");

        this.ess.reload();

        final List<Entity> entities = entitiesInWorld();
        assertEquals(1, entities.size(),
                "a skinned npc whose player-shaped entity could not be built left " + entities
                        + " in the world instead of falling back to its type");
        assertTrue(entities.get(0) instanceof Zombie,
                "the fallback entity is not the zombie the definition names: " + entities.get(0).getType());
        assertEquals(FormatUtil.replaceFormat("&cGuard"), entities.get(0).getCustomName(),
                "the fallback entity lost the npc's name");
    }

    @Test
    public void aSkinNameTheLookupCannotAnswerLeavesTheNpcStandingAsItsType() {
        writeNpcs("npcs:\n"
                + "  guard:\n"
                + "    world: npcskinworld\n"
                + "    x: 6.5\n"
                + "    y: 64.0\n"
                + "    z: 6.5\n"
                + "    name: '&cGuard'\n"
                + "    type: ZOMBIE\n"
                + "    skin: Nobody here\n");

        this.ess.reload();
        this.server.getScheduler().waitAsyncTasksFinished();
        this.server.getScheduler().performTicks(2L);

        final List<Entity> entities = entitiesInWorld();
        assertEquals(1, entities.size(),
                "an npc whose skin name the lookup could not answer left " + entities
                        + " in the world instead of falling back to its type");
        assertTrue(entities.get(0) instanceof Zombie,
                "the fallback entity is not the zombie the definition names: " + entities.get(0).getType());
    }

    private List<Entity> entitiesInWorld() {
        final List<Entity> found = new ArrayList<>();
        for (final Entity entity : this.world.getEntities()) {
            if (entity.getScoreboardTags().contains(Npcs.TAG)) {
                found.add(entity);
            }
        }
        return found;
    }

    private PlayerMock adminAt(final double x, final double z) {
        final PlayerMock builder = this.server.addPlayer("npc_skin_admin");
        builder.teleport(new Location(this.world, x, 64.0D, z));
        this.attachments.add(builder.addAttachment(this.ess, "essence.npc", true));
        this.attachments.add(builder.addAttachment(this.ess, "essence.npc.admin", true));
        return builder;
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private boolean said(final PlayerMock player, final String fragment) {
        String message = player.nextMessage();
        for (int count = 0; message != null && count < 20; count++) {
            if (message.contains(fragment)) {
                return true;
            }
            message = player.nextMessage();
        }
        return false;
    }

    private File npcsFile() {
        return new File(this.ess.getDataFolder(), "npcs.yml");
    }

    private void writeNpcs(final String yaml) {
        try {
            Files.write(npcsFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write npcs.yml for the case", ex);
        }
    }

    private String readNpcFile() {
        try {
            return new String(Files.readAllBytes(npcsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("npcs.yml was never written", ex);
        }
    }
}
