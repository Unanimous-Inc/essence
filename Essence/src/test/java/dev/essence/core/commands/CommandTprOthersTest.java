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

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /tpr <location> <player>} without {@code essence.tpr.others}: the target falls back to the sender, so the
 * random teleport runs for the wrong account and the caller is told it succeeded.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandTprOthersTest {

    /** The group the fixture configures for a loaded world. */
    private static final String GROUP = "plains";
    private static final String WORLD = "tprOthersWorld";

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld(WORLD);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeTprYml() throws IOException {
        EssenceConfiguration.flushPendingWrites();
        Files.write(this.tprFile().toPath(), tprYml().getBytes(StandardCharsets.UTF_8));
        this.ess.getRandomTeleport().reloadConfig();
    }

    @Test
    public void aNamedPlayerIsRefusedWithoutTheOthersNode() throws Exception {
        final PlayerMock sender = this.server.addPlayer("tprSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("tprTarget");
        this.ess.getUser(target);
        this.drain(sender);

        final Commandtpr command = new Commandtpr();
        command.setEssence(this.ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, user, "tpr", new String[]{"plains", "tprTarget"}),
                "/tpr plains Somebody without essence.tpr.others ran the random teleport for the sender while naming "
                        + "the player who was left where they stood");

        assertEquals(this.expected("noPerm", "essence.tpr.others"), plain(thrown.getMessage()));
        assertNull(sender.nextMessage(),
                "the refused /tpr still announced a teleport, and the teleport it announced was the sender's own");
    }

    private File tprFile() {
        return this.ess.getRandomTeleport().getFile();
    }

    private static String tprYml() {
        return "locations:\n"
                + "  " + GROUP + ":\n"
                + "    center:\n"
                + "      world: " + WORLD + "\n"
                + "      world-name: " + WORLD + "\n"
                + "      x: -40.0\n"
                + "      y: 64.0\n"
                + "      z: -40.0\n"
                + "      yaw: 0.0\n"
                + "      pitch: 0.0\n"
                + "    min-range: 10.0\n"
                + "    max-range: 100.0\n";
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
