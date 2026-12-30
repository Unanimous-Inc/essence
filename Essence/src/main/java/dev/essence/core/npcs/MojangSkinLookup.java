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

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Asks Mojang's profile API for the texture of a player name: the name to a uuid through
 * {@code api.mojang.com/users/profiles/minecraft/<name>}, then the uuid to its signed texture through
 * {@code sessionserver.mojang.com/session/minecraft/profile/<uuid>?unsigned=false}.
 *
 * <p>Every failure — an unknown name, an HTTP error, a malformed answer, a timeout — answers null, so the caller
 * falls back to the NPC's entity type instead of failing to spawn. The lookup blocks, so the store calls it off the
 * main thread.</p>
 */
public final class MojangSkinLookup implements SkinLookup {

    private static final String PROFILE_URL = "https://api.mojang.com/users/profiles/minecraft/";
    private static final String SESSION_URL = "https://sessionserver.mojang.com/session/minecraft/profile/";
    private static final int TIMEOUT_MS = 5000;

    @Override
    public NpcSkin lookup(final String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        final String trimmed = name.trim();
        final String uuid = profileId(trimmed);
        if (uuid == null) {
            return null;
        }
        return texture(trimmed, uuid);
    }

    private static String profileId(final String name) {
        final JsonObject profile = fetch(PROFILE_URL + name);
        if (profile == null || !profile.has("id")) {
            return null;
        }
        return profile.get("id").getAsString();
    }

    private static NpcSkin texture(final String name, final String uuid) {
        final JsonObject profile = fetch(SESSION_URL + uuid + "?unsigned=false");
        if (profile == null || !profile.has("properties")) {
            return null;
        }
        final JsonArray properties = profile.getAsJsonArray("properties");
        for (final JsonElement element : properties) {
            final JsonObject property = element.getAsJsonObject();
            if (!"textures".equals(property.has("name") ? property.get("name").getAsString() : "")) {
                continue;
            }
            final String value = property.has("value") ? property.get("value").getAsString() : "";
            final String signature = property.has("signature") ? property.get("signature").getAsString() : "";
            if (!value.isEmpty()) {
                return new NpcSkin(name, value, signature);
            }
        }
        return null;
    }

    private static JsonObject fetch(final String address) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                return new Gson().fromJson(reader, JsonObject.class);
            }
        } catch (final IOException | RuntimeException unreachable) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
