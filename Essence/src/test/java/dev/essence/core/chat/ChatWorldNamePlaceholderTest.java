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
package dev.essence.core.chat;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a chat format can name the sender's full world distinct from the world alias.
 *
 * <p>{@code {WORLD}} is documented as the world alias and {@code {WORLDNAME}} as the full world name, but
 * {@code Settings.ChatFormatConfigSupplier#get} mapped both placeholders onto slot 1 and
 * {@code AbstractChatHandler} filled only slots 0-9, so a format asking for the world name printed the
 * alias twice. The format used here separates the three world placeholders with bars so the line says
 * which value landed in which slot.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ChatWorldNamePlaceholderTest {

    private static final String WORLD = "chatfullname";
    private static final String ALIAS = "AliasLand";
    private static final String CONFIGURED_FORMAT = "&7{WORLD}|{WORLDNAME}|{SHORTWORLDNAME}|{DISPLAYNAME}&7:&r {MESSAGE}";

    private final List<PlayerMock> created = new ArrayList<>();

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.world = this.server.addSimpleWorld(WORLD);
        this.setWorldAlias(WORLD, ALIAS);
        this.writeChatFormat(CONFIGURED_FORMAT);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @AfterEach
    public void resetPlayers() {
        Essence.TESTING = true;
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void theWorldNamePlaceholderCarriesTheFullWorldNameAndTheWorldPlaceholderTheAlias() {
        final PlayerMock speaker = this.server.addPlayer("chatWorldNamer");
        speaker.teleport(this.world.getSpawnLocation());
        this.created.add(speaker);

        final AsyncPlayerChatEvent event = this.say(speaker, "hello");

        final String format = event.getFormat();
        assertTrue(format.contains(ALIAS + "|" + WORLD + "|C|"),
                "a format asking for the alias, the full world name and the short world name printed something "
                        + "else in those slots: [" + format + "]");
        assertFalse(format.contains(WORLD + "0"),
                "the full-name placeholder was substituted as the alias followed by a leftover digit, so slot 10 "
                        + "is being read as slot 1: [" + format + "]");
    }

    private AsyncPlayerChatEvent say(final PlayerMock speaker, final String message) {
        final Set<Player> audience = new HashSet<>();
        audience.add(speaker);
        final AsyncPlayerChatEvent event = new AsyncPlayerChatEvent(false, speaker, message, audience);
        this.server.getPluginManager().callEvent(event);
        return event;
    }

    private void setWorldAlias(final String worldName, final String alias) {
        try {
            final Field field = Settings.class.getDeclaredField("worldAliases");
            field.setAccessible(true);
            final Map<String, String> aliases = new HashMap<>();
            aliases.put(worldName.toLowerCase(Locale.ENGLISH), alias);
            field.set(this.ess.getSettings(), aliases);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer keeps its world aliases in a worldAliases field, so the "
                    + "world alias cannot be supplied to the chat formatter", ex);
        }
    }

    private void writeChatFormat(final String format) {
        try {
            final Settings settings = (Settings) this.ess.getSettings();
            final Field configField = Settings.class.getDeclaredField("config");
            configField.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) configField.get(settings);
            config.setProperty("chat.format", format);

            final Field formatsField = Settings.class.getDeclaredField("chatFormats");
            formatsField.setAccessible(true);
            final Object formats = formatsField.get(settings);
            final Method clear = formats.getClass().getDeclaredMethod("clear");
            clear.setAccessible(true);
            clear.invoke(formats);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer keeps its chat format source in a config field and its "
                    + "cache in a chatFormats field, so the chat format cannot be configured for this test", ex);
        }
    }
}
