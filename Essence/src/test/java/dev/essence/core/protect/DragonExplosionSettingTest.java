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
package dev.essence.core.protect;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.spongepowered.configurate.CommentedConfigurationNode;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Pins that the switch which shows the ender dragon's fake explosion can be reached at all.
 *
 * <p>{@link EssenceProtectEntityListener} cancels the dragon's block damage when
 * {@code protect.prevent.enderdragon-blockdamage} is on - the shipped default is on - and then reads
 * {@code protect.enderdragon-fakeexplosions} to decide whether to show the effect instead. That key was in no
 * shipped config, so on every default server the dragon broke nothing and showed nothing, and there was no file a
 * person could edit to change it.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class DragonExplosionSettingTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("dragonWorld");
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

    @Test
    public void theShippedConfigOffersTheFakeExplosionSwitch() {
        final CommentedConfigurationNode node = ((Settings) this.ess.getSettings()).getConfig()
                .getRootNode().node("protect", "enderdragon-fakeexplosions");

        assertFalse(node.virtual(),
                "the shipped config has no protect.enderdragon-fakeexplosions key: if the setting the listener reads"
                        + " is absent from the file every server starts from, the ender dragon's block damage is"
                        + " cancelled with nothing shown and no file a person can edit to turn the effect back on");
        assertFalse(node.getBoolean(),
                "the switch shipped on: it has to stay off, because turning it on changes what a default server shows");
    }
}
