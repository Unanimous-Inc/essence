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
package dev.essence.core.config;

import dev.essence.core.Essence;
import dev.essence.core.IConf;

import java.io.File;

/** Configuration for the built-in Essence menus, stored in gui.yml. */
public final class GuiConfig implements IConf {

    private final EssenceConfiguration config;

    public GuiConfig(final Essence ess) {
        config = new EssenceConfiguration(new File(ess.getDataFolder(), "gui.yml"), "/gui.yml", Essence.class);
        config.load();
    }

    public EssenceConfiguration getConfig() {
        return config;
    }

    @Override
    public void reloadConfig() {
        config.load();
    }
}
