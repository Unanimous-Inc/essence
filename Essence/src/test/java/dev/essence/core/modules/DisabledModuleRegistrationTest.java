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
package dev.essence.core.modules;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a module switched off in {@code config.yml} registers nothing: no listener of its own, no command class
 * or alias, and no live repeating task.
 *
 * <p>The modules covered are the ones that carry a {@code modules.<id>.enabled} switch and either own a dedicated
 * listener or own a repeating task: signs, worlds, selectors, holograms, NPCs, chest shops, market, punishments,
 * mobstack/spawners, warps, stats, crates, perworld, pvp, enchants, death, timedranks, channels, quests, anticheat,
 * chat, antibuild, protect, geoip, spawn, GUI, fun, bounties, trade, bossbar, HUD, jails, claims, blocklog and voting.
 * The full module set is covered for commands and aliases, including modules that only own commands.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class DisabledModuleRegistrationTest {

    private static final Map<String, String[]> MODULE_LISTENERS = listenerTable();
    private static final List<String> MODULE_TASK_PACKAGES = Arrays.asList(
            "dev.essence.core.bossbar.", "dev.essence.core.hud.", "dev.essence.core.holograms.",
            "dev.essence.core.auction.", "dev.essence.core.market.", "dev.essence.core.banks.",
            "dev.essence.core.stats.", "dev.essence.core.cmdstats.", "dev.essence.core.taxing.",
            "dev.essence.core.statusapi.", "dev.essence.core.events.", "dev.essence.core.anticheat.",
            "dev.essence.core.mobstack.", "dev.essence.core.gui.", "dev.essence.core.Backup");
    private static final String JAILS_LISTENER = "dev.essence.core.Jails$JailListener";

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private Set<String> allOnListeners;

    @BeforeAll
    public void loadPluginOnce() throws IOException {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("moduleoff");
        this.shippedConfig = readConfigFile();
        enableAllModules();
        this.allOnListeners = registeredListenerNames();
    }

    @AfterAll
    public void unloadPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @AfterEach
    public void restoreConfig() throws IOException {
        Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        new File(this.ess.getDataFolder(), "jail.yml").delete();
        this.ess.reload();
    }

    @Test
    public void aDisabledModulesOwnListenersAreNotRegistered() throws IOException {
        for (final Map.Entry<String, String[]> entry : MODULE_LISTENERS.entrySet()) {
            for (final String prefix : entry.getValue()) {
                assertTrue(anyListenerStartsWith(this.allOnListeners, prefix),
                        "precondition: no listener under " + prefix + " was registered with every module on, so the"
                                + " table entry for module " + entry.getKey() + " cannot prove anything");
            }
        }

        disableAllModules();
        final Set<String> registered = registeredListenerNames();
        for (final Map.Entry<String, String[]> entry : MODULE_LISTENERS.entrySet()) {
            for (final String prefix : entry.getValue()) {
                assertFalse(anyListenerStartsWith(registered, prefix),
                        "module " + entry.getKey() + " is disabled, but its listener " + prefix
                                + " is still registered");
            }
        }
        assertTrue(registered.contains(Essence.class.getName() + "$EssenceWorldListener")
                || registered.contains("dev.essence.core.EssencePlayerListener"),
                "the shared plugin listeners disappeared too, so the listener check is vacuously empty");
    }

    @Test
    public void aDisabledModulesCommandsAreDisabled() throws IOException {
        disableAllModules();

        for (final CoreModule module : CoreModule.values()) {
            for (final String command : module.commands()) {
                assertTrue(this.ess.getSettings().isCommandDisabled(command),
                        "command /" + command + " of disabled module " + module.id() + " is not disabled");
                assertFalse(this.ess.getCommandMap().containsKey(command),
                        "command class for /" + command + " of disabled module " + module.id() + " is still loaded");
            }
        }
    }

    @Test
    public void aDisabledModulesCommandAliasesAreNotAvailable() throws IOException {
        assertFalse(this.ess.getSettings().isCommandDisabled("homes"),
                "precondition: with the homes module on, its alias is not disabled");

        disableAllModules();

        final Map<String, Map<String, Object>> declared = this.ess.getDescription().getCommands();
        for (final CoreModule module : CoreModule.values()) {
            for (final String command : module.commands()) {
                final Map<String, Object> definition = declared.get(command);
                if (definition == null) {
                    continue;
                }
                final Object aliases = definition.get("aliases");
                if (!(aliases instanceof Iterable)) {
                    continue;
                }
                for (final Object alias : (Iterable<?>) aliases) {
                    if (alias == null) {
                        continue;
                    }
                    final String label = alias.toString().trim().toLowerCase(Locale.ENGLISH);
                    assertTrue(this.ess.getSettings().isCommandDisabled(label),
                            "alias /" + label + " of /" + command + " from disabled module " + module.id()
                                    + " is still offered and tab-completed");
                }
            }
        }
    }

    @Test
    public void aModuleTurnedBackOnRegistersItsListenerAgain() throws IOException {
        disableOnly("npcs");
        assertFalse(this.registeredListenerNames().contains("dev.essence.core.npcs.NpcListener"),
                "the npcs listener stayed registered while the module was off");

        enableAllModules();
        assertTrue(this.registeredListenerNames().contains("dev.essence.core.npcs.NpcListener"),
                "turning the npcs module back on did not register its listener again");
    }

    @Test
    public void aCommandLoadedBeforeTheToggleIsReleased() throws IOException {
        this.server.dispatchCommand(this.server.getConsoleSender(), "home");
        assertTrue(this.ess.getCommandMap().containsKey("home"),
                "precondition: running /home while the homes module is on did not load its command class");

        disableOnly("homes");

        assertFalse(this.ess.getCommandMap().containsKey("home"),
                "the /home command class stayed loaded after the homes module was switched off");
    }

    @Test
    public void aDisabledJailsModuleDoesNotRegisterItsListenerWhenJailYmlReloads() throws IOException {
        assertFalse(this.registeredListenerNames().contains(JAILS_LISTENER),
                "precondition: no jail exists yet, so the jail listener must not be registered");

        disableOnly("jails");
        writeJailFile();
        reloadJailFile();

        assertFalse(this.registeredListenerNames().contains(JAILS_LISTENER),
                "the jails module is disabled, but reloading jail.yml registered the jail-block listener");
    }

    @Test
    public void reloadingJailYmlRegistersTheListenerWhileTheJailsModuleIsOn() throws IOException {
        writeJailFile();
        reloadJailFile();

        assertTrue(this.registeredListenerNames().contains(JAILS_LISTENER),
                "with the jails module on, reloading jail.yml did not register the jail-block listener");
    }

    @Test
    public void aDisabledModuleLeavesNoLiveRepeatingTask() throws Exception {
        final List<String> liveOn = liveTaskClasses();
        assertTrue(anyStartsWith(liveOn, "dev.essence.core.bossbar."),
                "precondition: no live bossbar task was seen with every module on, so the task probe sees nothing: "
                        + liveOn);

        disableAllModules();
        final List<String> liveOff = liveTaskClasses();
        for (final String taskClass : liveOff) {
            for (final String prefix : MODULE_TASK_PACKAGES) {
                assertFalse(taskClass.startsWith(prefix),
                        "disabled modules still run the repeating task " + taskClass);
            }
        }
    }

    private void writeJailFile() throws IOException {
        final File jailFile = new File(this.ess.getDataFolder(), "jail.yml");
        Files.write(jailFile.toPath(), ("jails:\n"
                + "  cell:\n"
                + "    world: moduleoff\n"
                + "    world-name: moduleoff\n"
                + "    x: 1.5\n"
                + "    y: 64.0\n"
                + "    z: 2.5\n"
                + "    yaw: 0.0\n"
                + "    pitch: 0.0\n").getBytes(StandardCharsets.UTF_8));
    }

    private void reloadJailFile() {
        this.server.dispatchCommand(this.server.getConsoleSender(), "ess reload jail.yml");
        this.server.getScheduler().performTicks(1L);
    }

    private static Map<String, String[]> listenerTable() {
        final Map<String, String[]> table = new LinkedHashMap<>();
        table.put("signs", new String[]{"dev.essence.core.signs."});
        table.put("worlds", new String[]{"dev.essence.core.worlds.WorldSettingsListener"});
        table.put("selectors", new String[]{"dev.essence.core.selectors.NativeSelectors"});
        table.put("holograms", new String[]{"dev.essence.core.holograms.HologramListener"});
        table.put("npcs", new String[]{"dev.essence.core.npcs.NpcListener"});
        table.put("chest-shops", new String[]{"dev.essence.core.shops.ChestShopsListener"});
        table.put("market", new String[]{"dev.essence.core.market.MarketListener"});
        table.put("punishments", new String[]{"dev.essence.core.punishments.PunishmentMenuListener"});
        table.put("mobstack", new String[]{"dev.essence.core.mobstack.MobStackListener",
            "dev.essence.core.mobstack.SpawnerBlockListener", "dev.essence.core.mobstack.SpawnerUpgradeListener",
            "dev.essence.core.mobstack.SpawnerDropListener"});
        table.put("warps", new String[]{"dev.essence.core.warps.WarpMenuListener"});
        table.put("stats", new String[]{"dev.essence.core.stats.StatsListener"});
        table.put("crates", new String[]{"dev.essence.core.crates.CrateListener"});
        table.put("perworld", new String[]{"dev.essence.core.perworld.PerWorldListener"});
        table.put("pvp", new String[]{"dev.essence.core.pvp.PvpListener"});
        table.put("enchants", new String[]{"dev.essence.core.enchants.EnchantListener"});
        table.put("death", new String[]{"dev.essence.core.death.DeathListener"});
        table.put("timedranks", new String[]{"dev.essence.core.timedranks.TimedRanksListener"});
        table.put("channels", new String[]{"dev.essence.core.channels.ChannelChatListener"});
        table.put("quests", new String[]{"dev.essence.core.quests.QuestsListener"});
        table.put("anticheat", new String[]{"dev.essence.core.anticheat.AnticheatListener",
            "dev.essence.core.anticheat.AnticheatStaffMenuListener"});
        table.put("chat", new String[]{"dev.essence.core.chat.processing."});
        table.put("antibuild", new String[]{"dev.essence.core.antibuild."});
        table.put("protect", new String[]{"dev.essence.core.protect."});
        table.put("geoip", new String[]{"dev.essence.core.geoip.GeoIPListener"});
        table.put("spawn", new String[]{"dev.essence.core.spawn.SpawnListener"});
        table.put("gui", new String[]{"dev.essence.core.gui.MenuListener", "dev.essence.core.gui.MenuInputListener",
            "dev.essence.core.gui.GuiSignListener"});
        table.put("fun", new String[]{"dev.essence.core.TNTExplodeListener"});
        table.put("bounties", new String[]{"dev.essence.core.BountyListener"});
        table.put("trade", new String[]{"dev.essence.core.trade.TradeListener"});
        table.put("bossbar", new String[]{"dev.essence.core.bossbar.BossBarListener"});
        table.put("hud", new String[]{"dev.essence.core.hud.HudListener"});
        table.put("claims", new String[]{"dev.essence.core.claims.ClaimListener"});
        table.put("blocklog", new String[]{"dev.essence.core.blocklog.BlockLogListener"});
        table.put("voting", new String[]{"dev.essence.core.voting.VoteJoinListener"});
        return Collections.unmodifiableMap(table);
    }

    private static boolean anyListenerStartsWith(final Set<String> names, final String prefix) {
        for (final String name : names) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyStartsWith(final List<String> names, final String prefix) {
        for (final String name : names) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private Set<String> registeredListenerNames() {
        final Set<String> names = new TreeSet<>();
        for (final RegisteredListener listener : HandlerList.getRegisteredListeners(this.ess)) {
            names.add(listener.getListener().getClass().getName());
        }
        return names;
    }

    private List<String> liveTaskClasses() throws Exception {
        final Field tasksField = this.server.getScheduler().getClass().getDeclaredField("scheduledTasks");
        tasksField.setAccessible(true);
        final Object taskList = tasksField.get(this.server.getScheduler());
        assertNotNull(taskList, "could not reach the scheduler's task list");
        final Method current = taskList.getClass().getDeclaredMethod("getCurrentTaskList");
        current.setAccessible(true);
        @SuppressWarnings("unchecked")
        final List<BukkitTask> tasks = (List<BukkitTask>) current.invoke(taskList);
        final List<String> live = new ArrayList<>();
        for (final BukkitTask task : tasks) {
            if (task.isCancelled()) {
                continue;
            }
            final Object body = taskBody(task);
            if (body != null) {
                live.add(body.getClass().getName());
            }
        }
        return live;
    }

    private static Object taskBody(final Object task) throws Exception {
        Class<?> type = task.getClass();
        while (type != null) {
            for (final String fieldName : Arrays.asList("runnable", "consumer")) {
                try {
                    final Field field = type.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    return field.get(task);
                } catch (final NoSuchFieldException ignored) {
                    // the field is declared on another class up the hierarchy
                }
            }
            type = type.getSuperclass();
        }
        return null;
    }

    private byte[] readConfigFile() throws IOException {
        return Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
    }

    private void writeModules(final Map<String, Boolean> states) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (final Map.Entry<String, Boolean> entry : states.entrySet()) {
            config.set("modules." + entry.getKey() + ".enabled", entry.getValue());
        }
        config.save(file);
        this.ess.reload();
    }

    private void enableAllModules() throws IOException {
        final Map<String, Boolean> states = new LinkedHashMap<>();
        for (final CoreModule module : CoreModule.values()) {
            states.put(module.id(), Boolean.TRUE);
        }
        writeModules(states);
    }

    private void disableAllModules() throws IOException {
        final Map<String, Boolean> states = new LinkedHashMap<>();
        for (final CoreModule module : CoreModule.values()) {
            states.put(module.id(), Boolean.FALSE);
        }
        writeModules(states);
    }

    private void disableOnly(final String moduleId) throws IOException {
        final Map<String, Boolean> states = new LinkedHashMap<>();
        for (final CoreModule module : CoreModule.values()) {
            states.put(module.id(), !module.id().equals(moduleId));
        }
        writeModules(states);
    }
}
