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
package dev.essence.core.config.reload;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Jails;
import dev.essence.core.Settings;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Describes every configuration file a reload can be asked for, in the order a full reload applies them.
 * <p>
 * The order matches the order the stores are built in, because a later store can read values an earlier one has just
 * reloaded. A store that is absent (an addon that failed to initialise, a resolver that did not register) is left out
 * rather than described with a null owner.
 */
public final class EssenceConfigFiles {

    private EssenceConfigFiles() {
    }

    /**
     * Builds the descriptors for a running plugin.
     *
     * @param ess the plugin whose stores are reloaded
     * @return the descriptors, in reload order
     */
    public static List<ConfigFile> build(final Essence ess) {
        final List<ConfigFile> files = new ArrayList<>();
        final Settings settings = (Settings) ess.getSettings();

        files.add(ConfigFile.builder("config", "config.yml", settings)
                .writtenByPlugin(true)
                .files(settings.getConfigFile())
                .configuration(settings::getConfig)
                .build());

        files.add(ConfigFile.builder("gui", "gui.yml", ess.getGuiConfig())
                .files(ess.getGuiConfig().getConfig().getFile())
                .configuration(() -> ess.getGuiConfig().getConfig())
                .build());

        files.add(ConfigFile.builder("kits", "kits.yml", ess.getKits())
                .writtenByPlugin(true)
                .files(() -> kitFiles(ess))
                .configuration(ess.getKits()::getRootConfig)
                .snapshot(() -> ConfigSnapshots.ofKits(ess.getKits()))
                .validator(ConfigValidators.kits())
                .build());

        files.add(ConfigFile.builder("tpr", "tpr.yml", ess.getRandomTeleport())
                .writtenByPlugin(true)
                .files(ess.getRandomTeleport().getFile())
                .configuration(ess.getRandomTeleport()::getConfig)
                .snapshot(() -> ConfigSnapshots.ofRandomTeleport(ess.getRandomTeleport()))
                .build());

        files.add(ConfigFile.builder("warps", "warps/*.yml", ess.getWarps())
                .writtenByPlugin(true)
                .files(() -> yamlIn(new File(ess.getDataFolder(), "warps")))
                .snapshot(() -> ConfigSnapshots.ofWarps(ess.getWarps()))
                .validator(ConfigValidators.warps())
                .build());

        files.add(ConfigFile.builder("worth", "worth.yml", ess.getWorth())
                .writtenByPlugin(true)
                .files(ess.getWorth().getFile())
                .configuration(ess.getWorth()::getConfig)
                .snapshot(() -> ess.getWorth().getPriceTable())
                .validator(ConfigValidators.worth())
                .build());

        files.add(itemDb(ess));

        if (ess.getCustomItemResolver() != null) {
            files.add(ConfigFile.builder("custom_items", "custom_items.yml", ess.getCustomItemResolver())
                    .writtenByPlugin(true)
                    .files(ess.getCustomItemResolver().getConfig().getFile())
                    .configuration(ess.getCustomItemResolver()::getConfig)
                    .snapshot(() -> ConfigSnapshots.ofCustomItems(ess.getCustomItemResolver()))
                    .build());
        }

        final Jails jails = (Jails) ess.getJails();
        files.add(ConfigFile.builder("jail", "jail.yml", jails)
                .writtenByPlugin(true)
                .files(jails.getConfig().getFile())
                .configuration(jails::getConfig)
                .snapshot(() -> ConfigSnapshots.ofJails(jails))
                .build());

        files.add(ConfigFile.builder("warn", "warn.yml", ess.getWarnings())
                .writtenByPlugin(true)
                .files(ess.getWarnings().getConfig().getFile())
                .configuration(ess.getWarnings()::getConfig)
                .snapshot(() -> ConfigSnapshots.ofWarnings(ess.getWarnings()))
                .build());

        files.add(ConfigFile.builder("bounties", "bounties.yml", ess.getBounties())
                .writtenByPlugin(true)
                .files(ess.getBounties().getConfig().getFile())
                .configuration(ess.getBounties()::getConfig)
                .snapshot(() -> ConfigSnapshots.ofBounties(ess.getBounties()))
                .build());

        files.add(ConfigFile.builder("bossbars", "bossbars.yml", ess.getBossBars())
                .writtenByPlugin(true)
                .files(ess.getBossBars().getConfig().getFile())
                .configuration(ess.getBossBars()::getConfig)
                .snapshot(() -> ConfigSnapshots.ofBossBars(ess.getBossBars()))
                .build());

        if (ess.getGeoIP() != null) {
            files.add(ConfigFile.builder("geoip", "geoip.yml", ess.getGeoIP())
                    .writtenByPlugin(true)
                    .files(ess.getGeoIP().getConfig().getFile())
                    .configuration(ess.getGeoIP()::getConfig)
                    .build());
        }

        return files;
    }

    private static ConfigFile itemDb(final Essence ess) {
        final boolean csv = "csv".equalsIgnoreCase(ess.getSettings().getItemDbType());
        final File file = new File(ess.getDataFolder(), csv ? "items.csv" : "items.json");
        return ConfigFile.builder("items", file.getName(), (IConf) ess.getItemDb())
                .notYaml()
                .files(file)
                .validator(csv ? ConfigValidators.itemCsv() : ConfigValidators.itemJson())
                .build();
    }

    private static List<File> kitFiles(final Essence ess) {
        final List<File> files = new ArrayList<>();
        files.add(ess.getKits().getFile());
        files.addAll(yamlIn(new File(ess.getDataFolder(), "kits")));
        return files;
    }

    private static List<File> yamlIn(final File folder) {
        final List<File> files = new ArrayList<>();
        final File[] listing = folder.listFiles();
        if (listing == null) {
            return files;
        }
        for (final File file : listing) {
            if (file.isFile() && file.getName().endsWith(".yml")) {
                files.add(file);
            }
        }
        return files;
    }
}
