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
import org.bukkit.Location;
import org.bukkit.entity.Entity;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Spawns a skinned NPC as a player-shaped entity through the server's own classes.
 *
 * <p>Bukkit has no call that spawns a player entity, so the smallest reflective route is taken: a
 * {@code net.minecraft.server.level.ServerPlayer} built from a {@code GameProfile} that carries the signed
 * {@code textures} property, placed through the player list the way a joining player is. The class is not on the
 * compile classpath (the plugin compiles against the API jar), so every class and member is looked up by name at
 * spawn time; a server that does not expose them, or a build whose signatures moved, answers null and
 * {@link Npcs} falls back to the configured entity type with one warning in the log.</p>
 */
final class SkinnedPlayer {

    private static final String CRAFT_SERVER = "org.bukkit.craftbukkit.CraftServer";
    private static final String CRAFT_WORLD = "org.bukkit.craftbukkit.CraftWorld";
    private static final String MINECRAFT_SERVER = "net.minecraft.server.MinecraftServer";
    private static final String SERVER_LEVEL = "net.minecraft.server.level.ServerLevel";
    private static final String SERVER_PLAYER = "net.minecraft.server.level.ServerPlayer";
    private static final String CLIENT_INFORMATION = "net.minecraft.server.level.ClientInformation";
    private static final String GAME_PROFILE = "com.mojang.authlib.GameProfile";
    private static final String PROPERTY = "com.mojang.authlib.properties.Property";
    private static final String CONNECTION = "net.minecraft.network.Connection";
    private static final String PACKET_FLOW = "net.minecraft.network.protocol.PacketFlow";
    private static final String COOKIE = "net.minecraft.server.network.CommonListenerCookie";

    private static volatile boolean warned;

    private SkinnedPlayer() {
    }

    /**
     * Spawns one player-shaped entity carrying a skin, or answers null when this server cannot build one.
     *
     * @param ess the plugin, for the one log line a refused spawn leaves
     * @param at where the NPC stands
     * @param displayName the name the entity is known by on the client
     * @param skin the skin with its signed texture
     * @return the spawned entity, or null when it could not be built
     */
    static Entity spawn(final Essence ess, final Location at, final String displayName, final NpcSkin skin) {
        if (skin == null || !skin.hasTexture()) {
            return null;
        }
        try {
            final Object minecraftServer = call(at.getWorld().getClass().getClassLoader() == null
                    ? ess.getServer() : ess.getServer(), "getServer");
            final Object level = call(at.getWorld(), "getHandle");
            final Class<?> profileClass = Class.forName(GAME_PROFILE);
            final Object profile = profileClass.getConstructor(UUID.class, String.class)
                    .newInstance(UUID.randomUUID(), displayName.length() > 16 ? displayName.substring(0, 16) : displayName);
            final Object properties = call(profile, "getProperties");
            final Object property = Class.forName(PROPERTY)
                    .getConstructor(String.class, String.class, String.class)
                    .newInstance("textures", skin.getValue(), skin.getSignature());
            properties.getClass().getMethod("put", Object.class, Object.class).invoke(properties, "textures", property);

            final Class<?> serverPlayerClass = Class.forName(SERVER_PLAYER);
            final Class<?> clientInfoClass = Class.forName(CLIENT_INFORMATION);
            final Object clientInfo = clientInfoClass.getMethod("createDefault").invoke(null);
            final Constructor<?> constructor = serverPlayerClass.getConstructor(Class.forName(MINECRAFT_SERVER),
                    Class.forName(SERVER_LEVEL), profileClass, clientInfoClass);
            final Object npc = constructor.newInstance(minecraftServer, level, profile, clientInfo);
            npc.getClass().getMethod("setPos", double.class, double.class, double.class)
                    .invoke(npc, at.getX(), at.getY(), at.getZ());

            final Object playerList = call(minecraftServer, "getPlayerList");
            final Class<?> connectionClass = Class.forName(CONNECTION);
            final Class<?> packetFlowClass = Class.forName(PACKET_FLOW);
            final Object clientbound = Enum.valueOf(packetFlowClass.asSubclass(Enum.class), "CLIENTBOUND");
            final Object connection = connectionClass.getConstructor(packetFlowClass).newInstance(clientbound);
            final Class<?> cookieClass = Class.forName(COOKIE);
            final Object cookie = cookieClass.getMethod("createInitial", profileClass, boolean.class)
                    .invoke(null, profile, Boolean.TRUE);
            playerList.getClass().getMethod("placeNewPlayer", connectionClass, serverPlayerClass, cookieClass)
                    .invoke(playerList, connection, npc, cookie);

            final Object bukkit = call(npc, "getBukkitEntity");
            return bukkit instanceof Entity ? (Entity) bukkit : null;
        } catch (final Throwable refused) {
            warnOnce(ess, refused);
            return null;
        }
    }

    private static Object call(final Object target, final String method) throws Exception {
        final Method found = target.getClass().getMethod(method);
        return found.invoke(target);
    }

    private static void warnOnce(final Essence ess, final Throwable refused) {
        if (warned) {
            return;
        }
        warned = true;
        Essence.getWrappedLogger().warning("A player-shaped NPC could not be spawned, so NPC skins fall back to the"
                + " configured entity type: " + refused);
    }
}
