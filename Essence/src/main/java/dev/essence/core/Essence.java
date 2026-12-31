/*
 * Essentials - a bukkit plugin
 * Copyright (C) 2011  Essentials Team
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
package dev.essence.core;

import dev.essence.core.adventure.AdventureFacet;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.adventure.ComponentHolder;
import dev.essence.core.adventure.PaperAdventureFacet;
import dev.essence.core.adventure.SpigotAdventureFacet;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.core.commands.IEssenceCommand;
import dev.essence.core.commands.NoChargeException;
import dev.essence.core.commands.NotEnoughArgumentsException;
import dev.essence.core.commands.PlayerNotFoundException;
import dev.essence.core.commands.QuietAbortException;
import dev.essence.core.economy.EconomyLayers;
import dev.essence.core.economy.vault.VaultEconomyProvider;
import dev.essence.core.items.AbstractItemDb;
import dev.essence.core.items.CustomItemResolver;
import dev.essence.core.items.FlatItemDb;
import dev.essence.core.items.LegacyItemDb;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.monitoring.SentryReporter;
import dev.essence.core.perm.PermissionsDefaults;
import dev.essence.core.perm.PermissionsHandler;
import dev.essence.core.signs.SignBlockListener;
import dev.essence.core.signs.SignEntityListener;
import dev.essence.core.selectors.NativeSelectors;
import dev.essence.core.signs.SignPlayerListener;
import dev.essence.core.textreader.IText;
import dev.essence.core.textreader.KeywordReplacer;
import dev.essence.core.textreader.SimpleTextInput;
import dev.essence.core.updatecheck.UpdateChecker;
import dev.essence.core.userstorage.ModernUserMap;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.ModernPaperEnvironment;
import dev.essence.core.utils.PasteUtil;
import dev.essence.core.utils.VersionUtil;
import io.papermc.lib.PaperLib;
import dev.essence.legacy.api.Economy;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.IItemDb;
import dev.essence.legacy.api.IJails;
import dev.essence.legacy.api.ISettings;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.nms.refl.providers.ReflDataWorldInfoProvider;
import dev.essence.legacy.nms.refl.providers.ReflFormattedCommandAliasProvider;
import dev.essence.legacy.nms.refl.providers.ReflKnownCommandsProvider;
import dev.essence.legacy.nms.refl.providers.ReflOnlineModeProvider;
import dev.essence.legacy.nms.refl.providers.ReflPersistentDataProvider;
import dev.essence.legacy.nms.refl.providers.ReflServerStateProvider;
import dev.essence.legacy.nms.refl.providers.ReflSpawnEggProvider;
import dev.essence.legacy.nms.refl.providers.ReflSpawnerBlockProvider;
import dev.essence.legacy.nms.refl.providers.ReflSyncCommandsProvider;
import dev.essence.legacy.provider.InventoryViewProvider;
import dev.essence.legacy.provider.KnownCommandsProvider;
import dev.essence.legacy.provider.PlayerLocaleProvider;
import dev.essence.legacy.provider.ProviderListener;
import dev.essence.legacy.provider.ServerStateProvider;
import dev.essence.legacy.provider.providers.BaseBannerDataProvider;
import dev.essence.legacy.provider.providers.BaseInventoryViewProvider;
import dev.essence.legacy.provider.providers.BlockMetaSpawnerItemProvider;
import dev.essence.legacy.provider.providers.BukkitMaterialTagProvider;
import dev.essence.legacy.provider.providers.BukkitSpawnerBlockProvider;
import dev.essence.legacy.provider.providers.BukkitTileEntityProvider;
import dev.essence.legacy.provider.providers.FixedHeightWorldInfoProvider;
import dev.essence.legacy.provider.providers.FlatSpawnEggProvider;
import dev.essence.legacy.provider.providers.LegacyBannerDataProvider;
import dev.essence.legacy.provider.providers.LegacyBiomeNameProvider;
import dev.essence.legacy.provider.providers.LegacyPatternTypeProvider;
import dev.essence.legacy.provider.providers.ModernPatternTypeProvider;
import dev.essence.legacy.provider.providers.LegacyDamageEventProvider;
import dev.essence.legacy.provider.providers.LegacyInventoryViewProvider;
import dev.essence.legacy.provider.providers.LegacyItemUnbreakableProvider;
import dev.essence.legacy.provider.providers.LegacyPlayerLocaleProvider;
import dev.essence.legacy.provider.providers.LegacyPotionMetaProvider;
import dev.essence.legacy.provider.providers.LegacySpawnEggProvider;
import dev.essence.legacy.provider.providers.ModernDamageEventProvider;
import dev.essence.legacy.provider.providers.ModernDataWorldInfoProvider;
import dev.essence.legacy.provider.providers.ModernItemUnbreakableProvider;
import dev.essence.legacy.provider.providers.ModernPersistentDataProvider;
import dev.essence.legacy.provider.providers.ModernPlayerLocaleProvider;
import dev.essence.legacy.provider.providers.ModernPotionMetaProvider;
import dev.essence.legacy.provider.providers.ModernSignDataProvider;
import dev.essence.legacy.provider.providers.ModernSyncCommandsProvider;
import dev.essence.legacy.provider.providers.PaperBiomeKeyProvider;
import dev.essence.legacy.provider.providers.PaperContainerProvider;
import dev.essence.legacy.provider.providers.PaperKnownCommandsProvider;
import dev.essence.legacy.provider.providers.PaperMaterialTagProvider;
import dev.essence.legacy.provider.providers.PaperRecipeBookListener;
import dev.essence.legacy.provider.providers.PaperSerializationProvider;
import dev.essence.legacy.provider.providers.PaperServerStateProvider;
import dev.essence.legacy.provider.providers.PaperTickCountProvider;
import dev.essence.legacy.provider.providers.PaperTileEntityProvider;
import dev.essence.legacy.provider.providers.PrehistoricPotionMetaProvider;
import dev.essence.api.v2.services.BalanceTop;
import dev.essence.api.v2.services.mail.MailService;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.Objects;
import java.util.stream.Collectors;

import static dev.essence.core.I18n.tlLiteral;
import static dev.essence.core.I18n.tlLocale;

public class Essence extends JavaPlugin implements dev.essence.legacy.api.IEssence {
    private static final Logger BUKKIT_LOGGER = Logger.getLogger("Essence");
    /** The name a locale refresh that threw is reported under, beside the store names a reload reports. */
    private static final String MESSAGE_BUNDLE = "messages";
    private static Logger LOGGER = null;
    public static boolean TESTING = false;
    private final transient TNTExplodeListener tntListener = new TNTExplodeListener();
    private final transient Set<String> vanishedPlayers = new LinkedHashSet<>();
    private final transient Map<String, IEssenceCommand> commandMap = new HashMap<>();
    private final transient ProviderFactory providerFactory = new ProviderFactory(this);
    private transient ISettings settings;
    private transient dev.essence.core.config.GuiConfig guiConfig;
    private transient dev.essence.core.gui.MenuManager menus;
    private transient Jails jails;
    private transient Warnings warnings;
    private transient Bounties bounties;
    private transient dev.essence.core.trade.TradeManager trades;
    private transient dev.essence.core.bossbar.BossBars bossBars;
    private transient dev.essence.core.hud.Hud hud;
    private transient dev.essence.core.geoip.GeoIPListener geoIP;
    // Held so a reload re-registers this one listener instead of retaining another per reload.
    private transient EssencePluginListener pluginListener;
    private transient Warps warps;
    private transient Worlds worlds;
    private transient Worth worth;
    private transient List<IConf> confList;
    /** The stores the last {@link #reload()} could not apply, by the name each of them is logged under. */
    private transient volatile List<String> reloadFailures = Collections.emptyList();
    private transient Backup backup;
    private transient AbstractItemDb itemDb;
    /** The {@code item-db-type} value the database in {@link #itemDb} was built from, so a reload can name a change. */
    private transient volatile String itemDbTypeInForce;
    /** The line the last reload owed the operator for a value it re-read but cannot apply, or null when none. */
    private transient volatile String restartRequiredNote;
    private transient CustomItemResolver customItemResolver;
    private transient PermissionsHandler permissionsHandler;
    private transient AlternativeCommandsHandler alternativeCommandsHandler;
    @Deprecated
    private transient UserMap legacyUserMap;
    private transient ModernUserMap userMap;
    private transient BalanceTopImpl balanceTop;
    private transient ExecuteTimer execTimer;
    private transient MailService mail;
    private transient I18n i18n;
    private transient MetricsWrapper metrics;
    private transient EssenceTimer timer;
    /** Whether {@link #onEnable} finished, so a reload applies the crash-reporting switches and a start-up one does not. */
    private transient boolean startupFinished = false;
    private transient ProviderListener recipeBookEventProvider;
    private transient Kits kits;
    private transient RandomTeleport randomTeleport;
    private transient dev.essence.core.config.reload.ConfigReloadService configReload;
    private transient dev.essence.core.config.reload.ConfigWatcher configWatcher;
    private transient dev.essence.core.config.reload.HomesReload homesReload;
    private transient dev.essence.core.config.edit.ConfigEditor configEditor;
    private transient UpdateChecker updateChecker;
    private transient AdventureFacet adventureFacet;
    private transient dev.essence.core.holograms.Holograms holograms;

    private transient dev.essence.core.channels.Channels channels;
    private transient dev.essence.core.npcs.Npcs npcs;
    private transient dev.essence.core.auction.AuctionHouse auctionHouse;
    private transient dev.essence.core.market.Market market;
    private transient dev.essence.core.punishments.Punishments punishments;
    private transient dev.essence.core.mobstack.MobStacker mobStacker;
    private transient dev.essence.core.mobstack.Spawners spawners;

    private transient dev.essence.core.mobstack.SpawnerUpgrades upgrades;
    private transient dev.essence.core.mobstack.SpawnerRunner spawnerRunner;
    private transient dev.essence.core.mobstack.SpawnerObtaining spawnerObtaining;

    private transient dev.essence.core.banks.Banks banks;

    private transient dev.essence.core.shops.ChestShops chestShops;
    private transient dev.essence.core.stats.Stats stats;
    private transient dev.essence.core.cmdstats.CmdStats cmdStats;
    private transient dev.essence.core.rewards.Rewards rewards;
    private transient dev.essence.core.voting.Voting voting;
    private transient dev.essence.core.claims.Claims claims;
    private transient dev.essence.core.crates.Crates crates;
    private transient dev.essence.core.events.Events events;
    private transient dev.essence.core.perworld.WorldSpawns worldSpawns;
    private transient dev.essence.core.pvp.Pvp pvp;
    private transient dev.essence.core.enchants.Enchants enchants;
    private transient dev.essence.core.itemfactory.ItemFactory itemFactory;
    private transient dev.essence.core.death.Deaths deaths;
    private transient dev.essence.core.reports.Reports reports;
    private transient dev.essence.core.tickets.Tickets tickets;
    private transient dev.essence.core.taxing.Taxing taxing;
    private transient dev.essence.core.timedranks.TimedRanks timedRanks;
    private transient dev.essence.core.blocklog.BlockLog blockLog;
    private transient dev.essence.core.quests.Quests quests;
    private transient dev.essence.core.statusapi.StatusApi statusApi;
    private transient dev.essence.core.anticheat.Anticheat anticheat;
    private final transient dev.essence.core.modules.ModuleRegistry modules = new dev.essence.core.modules.ModuleRegistry();

    static {
        EconomyLayers.init();
    }

    @Override
    public ISettings getSettings() {
        return settings;
    }

    /**
     * The chat channels store: which channel each player speaks in and the pacing that guards each line.
     *
     * @return the store
     */
    public dev.essence.core.channels.Channels getChannels() {
        if (this.channels == null) {
            this.channels = new dev.essence.core.channels.Channels(this);
        }
        return this.channels;
    }

    /**
     * The module registry: which feature modules exist and which are switched on in {@code config.yml}.
     *
     * @return the registry
     */
    public dev.essence.core.modules.ModuleRegistry getModules() {
        return this.modules;
    }

    @Override
    public void onLoad() {
        try {
            // Vault registers their Essence provider at low priority, so we have to use normal priority here
            Class.forName("net.milkbowl.vault.economy.Economy");
            getServer().getServicesManager().register(net.milkbowl.vault.economy.Economy.class, new VaultEconomyProvider(this), this, ServicePriority.Normal);
        } catch (final ClassNotFoundException ignored) {
            // Probably safer than fetching for the plugin as bukkit may not have marked it as enabled at this point in time
        }
    }

    @Override
    public void onEnable() {
        final long startupStart = System.currentTimeMillis();
        try {
            if (BUKKIT_LOGGER != super.getLogger()) {
                BUKKIT_LOGGER.setParent(super.getLogger());
            }
            LOGGER = EssenceLogger.getLoggerProvider(this);
            EssenceLogger.updatePluginLogger(this);
            // Saves asked for from another thread take their snapshot here, so a holder is never serialised while
            // the primary thread mutates it.
            dev.essence.core.config.EssenceConfiguration.setPrimaryThreadOwner(this);

            initAdventureFacet();

            execTimer = new ExecuteTimer();
            execTimer.start();

            final EssenceUpgrade upgrade = new EssenceUpgrade(this);
            upgrade.upgradeLang();
            execTimer.mark("AdventureUpgrade");

            i18n = new I18n(this);
            i18n.onEnable();
            execTimer.mark("I18n1");

            Console.setInstance(this);

            switch (VersionUtil.getServerSupportStatus()) {
                case NMS_CLEANROOM:
                    getLogger().severe(getAdventureFacet().miniToLegacy(tlLiteral("serverUnsupportedCleanroom")));
                    break;
                case DANGEROUS_FORK:
                    getLogger().severe(getAdventureFacet().miniToLegacy(tlLiteral("serverUnsupportedDangerous")));
                    break;
                case STUPID_PLUGIN:
                    getLogger().severe(getAdventureFacet().miniToLegacy(tlLiteral("serverUnsupportedDumbPlugins")));
                    break;
                case UNSTABLE:
                    getLogger().severe(getAdventureFacet().miniToLegacy(tlLiteral("serverUnsupportedMods")));
                    break;
                case OUTDATED:
                    getLogger().severe(getAdventureFacet().miniToLegacy(tlLiteral("serverUnsupported")));
                    break;
                case LIMITED:
                    getLogger().info(getAdventureFacet().miniToLegacy(tlLiteral("serverUnsupportedLimitedApi")));
                    break;
            }

            if (VersionUtil.getSupportStatusClass() != null) {
                getLogger().info(getAdventureFacet().miniToLegacy(tlLiteral("serverUnsupportedClass", VersionUtil.getSupportStatusClass())));
            }

            if (VersionUtil.getServerBukkitVersion().isSnapshot()) {
                getLogger().severe(getAdventureFacet().miniToLegacy(tlLiteral("serverSnapshot")));
            }

            if (PaperLib.isPaper() && !PaperLib.isVersion(13) && VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_13_0_R01)) {
                PaperLib.setCustomEnvironment(new ModernPaperEnvironment());
            }

            final PluginManager pm = getServer().getPluginManager();
            for (final Plugin plugin : pm.getPlugins()) {
                if (plugin.getDescription().getName().startsWith("Essence") && !plugin.getDescription().getVersion().equals(this.getDescription().getVersion()) && !plugin.getDescription().getName().equals("EssenceAntiCheat")) {
                    getLogger().warning(getAdventureFacet().miniToLegacy(tlLiteral("versionMismatch", plugin.getDescription().getName())));
                }
            }

            upgrade.beforeSettings();
            execTimer.mark("Upgrade");

            confList = new ArrayList<>();
            settings = new Settings(this);
            confList.add(settings);
            guiConfig = new dev.essence.core.config.GuiConfig(this);
            confList.add(guiConfig);
            execTimer.mark("Settings");

            upgrade.preModules();
            execTimer.mark("Upgrade2");

            mail = new MailServiceImpl(this);
            execTimer.mark("Init(Mail)");

            userMap = new ModernUserMap(this);
            legacyUserMap = new UserMap(userMap);
            execTimer.mark("Init(Usermap)");

            balanceTop = new BalanceTopImpl(this);
            execTimer.mark("Init(BalanceTop)");

            kits = new Kits(this);
            confList.add(kits);
            upgrade.convertKits();
            execTimer.mark("Kits");

            randomTeleport = new RandomTeleport(this);
            confList.add(randomTeleport);
            execTimer.mark("Init(RandomTeleport)");

            upgrade.afterSettings();
            execTimer.mark("Upgrade3");

            warps = new Warps(this.getDataFolder());
            confList.add(warps);
            execTimer.mark("Init(Warp)");

            // Before the store is built, so a server that has just been given the file starts on what is in it and a
            // server that never asked for one reports its absence once rather than twice.
            upgrade.seedWorldsYml();
            worlds = new Worlds(this.getDataFolder());
            confList.add(worlds);
            execTimer.mark("Init(Worlds)");

            worth = new Worth(this.getDataFolder());
            confList.add(worth);
            execTimer.mark("Init(Worth)");

            itemDb = getItemDbFromConfig();
            itemDbTypeInForce = settings.getItemDbType();
            confList.add(itemDb);
            execTimer.mark("Init(ItemDB)");

            customItemResolver = new CustomItemResolver(this);
            try {
                itemDb.registerResolver(this, "custom_items", customItemResolver);
                confList.add(customItemResolver);
            } catch (final Exception e) {
                e.printStackTrace();
                customItemResolver = null;
            }
            execTimer.mark("Init(CustomItemResolver)");

            jails = new Jails(this);
            confList.add(jails);
            execTimer.mark("Init(Jails)");

            warnings = new Warnings(this);
            confList.add(warnings);
            execTimer.mark("Init(Warnings)");

            bounties = new Bounties(this);
            confList.add(bounties);
            execTimer.mark("Init(Bounties)");

            trades = new dev.essence.core.trade.TradeManager(this);
            execTimer.mark("Init(Trades)");

            bossBars = new dev.essence.core.bossbar.BossBars(this);
            confList.add(bossBars);

            hud = new dev.essence.core.hud.Hud(this);
            confList.add(hud);

            holograms = new dev.essence.core.holograms.Holograms(this);
            confList.add(holograms);

            npcs = new dev.essence.core.npcs.Npcs(this);
            confList.add(npcs);

            auctionHouse = new dev.essence.core.auction.AuctionHouse(this);
            confList.add(auctionHouse);

            market = new dev.essence.core.market.Market(this);
            confList.add(market);

            punishments = new dev.essence.core.punishments.Punishments(this);
            confList.add(punishments);

            spawners = new dev.essence.core.mobstack.Spawners(this);
            confList.add(spawners);
            upgrades = new dev.essence.core.mobstack.SpawnerUpgrades(this);
            mobStacker = new dev.essence.core.mobstack.MobStacker(this);
            spawnerRunner = new dev.essence.core.mobstack.SpawnerRunner(this, spawners);
            spawnerObtaining = new dev.essence.core.mobstack.SpawnerObtaining(this);

            banks = new dev.essence.core.banks.Banks(this);
            confList.add(banks);

            stats = new dev.essence.core.stats.Stats(this);
            confList.add(stats);

            cmdStats = new dev.essence.core.cmdstats.CmdStats(this);
            confList.add(cmdStats);

            chestShops = new dev.essence.core.shops.ChestShops(this);
            confList.add(chestShops);

            rewards = new dev.essence.core.rewards.Rewards(this);
            confList.add(rewards);

            voting = new dev.essence.core.voting.Voting(this);
            confList.add(voting);

            claims = new dev.essence.core.claims.Claims(this);
            confList.add(claims);

            crates = new dev.essence.core.crates.Crates(this);
            confList.add(crates);

            events = new dev.essence.core.events.Events(this);
            confList.add(events);

            worldSpawns = new dev.essence.core.perworld.WorldSpawns(this);
            confList.add(worldSpawns);

            pvp = new dev.essence.core.pvp.Pvp(this);
            confList.add(pvp);

            enchants = new dev.essence.core.enchants.Enchants(this);
            confList.add(enchants);

            itemFactory = new dev.essence.core.itemfactory.ItemFactory(this);
            confList.add(itemFactory);

            deaths = new dev.essence.core.death.Deaths(this);
            confList.add(deaths);

            reports = new dev.essence.core.reports.Reports(this);
            confList.add(reports);

            tickets = new dev.essence.core.tickets.Tickets(this);
            confList.add(tickets);

            taxing = new dev.essence.core.taxing.Taxing(this);
            confList.add(taxing);
            timedRanks = new dev.essence.core.timedranks.TimedRanks(this);
            confList.add(timedRanks);

            blockLog = new dev.essence.core.blocklog.BlockLog(this);
            confList.add(blockLog);
            quests = new dev.essence.core.quests.Quests(this);
            confList.add(quests);

            statusApi = new dev.essence.core.statusapi.StatusApi(this);
            confList.add(statusApi);
            anticheat = new dev.essence.core.anticheat.Anticheat(this);
            execTimer.mark("Init(BossBars)");

            configReload = new dev.essence.core.config.reload.ConfigReloadService(this);
            configReload.afterApply(this::restoreSpawnerHolograms);
            homesReload = new dev.essence.core.config.reload.HomesReload(this);
            registerReloadTargets();
            configEditor = new dev.essence.core.config.edit.ConfigEditor(this, configReload);
            configWatcher = new dev.essence.core.config.reload.ConfigWatcher(this);
            startConfigWatcher();
            execTimer.mark("Init(ConfigReload)");

            EconomyLayers.onEnable(this);
            execTimer.mark("Init(EconomyLayers)");

            // Spawner item provider only uses one, but it's here for legacy...
            providerFactory.registerProvider(BlockMetaSpawnerItemProvider.class);

            // Spawner block providers
            providerFactory.registerProvider(ReflSpawnerBlockProvider.class, BukkitSpawnerBlockProvider.class);

            // Spawn Egg Providers
            providerFactory.registerProvider(LegacySpawnEggProvider.class, ReflSpawnEggProvider.class, FlatSpawnEggProvider.class);

            //Potion Meta Provider
            providerFactory.registerProvider(PrehistoricPotionMetaProvider.class, LegacyPotionMetaProvider.class, ModernPotionMetaProvider.class);

            //Banner Meta Provider
            providerFactory.registerProvider(LegacyBannerDataProvider.class, BaseBannerDataProvider.class);

            // Pattern Type Provider
            providerFactory.registerProvider(LegacyPatternTypeProvider.class, ModernPatternTypeProvider.class);

            // Server State Provider
            providerFactory.registerProvider(ReflServerStateProvider.class, PaperServerStateProvider.class);

            // Container Provider
            providerFactory.registerProvider(PaperContainerProvider.class);

            // Serialization Provider
            providerFactory.registerProvider(PaperSerializationProvider.class);

            // Known Commands Provider
            providerFactory.registerProvider(ReflKnownCommandsProvider.class, PaperKnownCommandsProvider.class);

            // Command Aliases Provider
            providerFactory.registerProvider(ReflFormattedCommandAliasProvider.class);

            // Material Tag Providers
            providerFactory.registerProvider(BukkitMaterialTagProvider.class, PaperMaterialTagProvider.class);

            // Sync Commands Provider
            providerFactory.registerProvider(ReflSyncCommandsProvider.class, ModernSyncCommandsProvider.class);

            // Persistent Data Provider
            providerFactory.registerProvider(ReflPersistentDataProvider.class, ModernPersistentDataProvider.class);

            // Online Mode Provider
            providerFactory.registerProvider(ReflOnlineModeProvider.class);

            // Unbreakable Provider
            providerFactory.registerProvider(LegacyItemUnbreakableProvider.class, ModernItemUnbreakableProvider.class);

            // World Info Provider
            providerFactory.registerProvider(FixedHeightWorldInfoProvider.class, ReflDataWorldInfoProvider.class, ModernDataWorldInfoProvider.class);

            // Sign Data Provider
            providerFactory.registerProvider(ModernSignDataProvider.class);

            // Player Locale Provider
            providerFactory.registerProvider(ModernPlayerLocaleProvider.class, LegacyPlayerLocaleProvider.class);

            // Damage Event Provider
            providerFactory.registerProvider(ModernDamageEventProvider.class, LegacyDamageEventProvider.class);

            // Inventory View Provider
            providerFactory.registerProvider(LegacyInventoryViewProvider.class, BaseInventoryViewProvider.class);

            // Biome Name Provider
            providerFactory.registerProvider(LegacyBiomeNameProvider.class);

            // Biome Key Provider
            providerFactory.registerProvider(PaperBiomeKeyProvider.class);

            // Tile Entity Provider
            providerFactory.registerProvider(BukkitTileEntityProvider.class, PaperTileEntityProvider.class);

            // Tick Count Provider
            providerFactory.registerProvider(PaperTickCountProvider.class);

            if (!TESTING) {
                providerFactory.finalizeRegistration();
            }

            // Event Providers
            if (PaperLib.isPaper()) {
                try {
                    Class.forName("com.destroystokyo.paper.event.player.PlayerRecipeBookClickEvent");
                    recipeBookEventProvider = new PaperRecipeBookListener(event -> {
                        if (this.getUser(((PlayerEvent) event).getPlayer()).isRecipeSee()) {
                            ((Cancellable) event).setCancelled(true);
                        }
                    });
                    if (getSettings().isDebug()) {
                        LOGGER.log(Level.INFO, "Registered Paper Recipe Book Event Listener");
                    }
                } catch (final ClassNotFoundException ignored) {
                }
            }

            execTimer.mark("Init(Providers)");
            // Geolocation used to live in the EssenceGeoIP addon. It is registered as a
            // reload listener so the reload() below also loads its config and database.
            geoIP = new dev.essence.core.geoip.GeoIPListener(this, getDataFolder());
            addReloadListener(geoIP);
            configReload.register("geoip.yml", geoIP::readCandidate, geoIP::applyCandidate, geoIP::problemsIn);
            reload();

            // The item spawn blacklist is loaded with all other settings, before the item
            // DB, but it depends on the item DB, so we need to reload it again here:
            ((Settings) settings)._lateLoadItemSpawnBlacklist();
            backup = new Backup(this);
            applyModuleTasks();
            permissionsHandler = new PermissionsHandler(this, settings.useBukkitPermissions());
            alternativeCommandsHandler = new AlternativeCommandsHandler(this);

            timer = new EssenceTimer(this);
            scheduleSyncRepeatingTask(timer, 1000, 50);

            Economy.setEss(this);
            dev.essence.core.placeholders.PlaceholderSupport.register(this);
            execTimer.mark("RegHandler");

            // Register /hat and /back default permissions
            PermissionsDefaults.registerAllBackDefaults();
            PermissionsDefaults.registerAllHatDefaults();

            metrics = new MetricsWrapper(this, MetricsWrapper.BSTATS_PLUGIN_ID, true, this);

            if (!TESTING) {
                updateChecker = new UpdateChecker(this);
                runTaskAsynchronously(SentryReporter.guard("async:version-check", () -> {
                    getLogger().log(Level.INFO, getAdventureFacet().miniToLegacy(tlLiteral("versionFetching")));
                    for (final ComponentHolder component : updateChecker.getVersionMessages(false, true, new CommandSource(this, Bukkit.getConsoleSender()))) {
                        getLogger().log(getSettings().isUpdateCheckEnabled() ? Level.WARNING : Level.INFO, getAdventureFacet().adventureToLegacy(component));
                    }
                }));
            }

            execTimer.mark("Init(External)");

            final String timeroutput = execTimer.end();
            if (getSettings().isDebug()) {
                LOGGER.log(Level.INFO, "Essence load " + timeroutput);
            }
            if (metrics != null) {
                metrics.recordStartupTime(System.currentTimeMillis() - startupStart);
            }

            // Last, with the plugin otherwise ready: crash reporting is off unless the operator asked for it, and a
            // client that cannot start costs one warning line rather than the plugin.
            this.startupFinished = true;
            this.applySentrySettings();
        } catch (final NumberFormatException ex) {
            handleCrash(ex);
        } catch (final Error ex) {
            handleCrash(ex);
            throw ex;
        }
        if (!TESTING) {
            getBackup().setPendingShutdown(false);
        }
    }

    // Returns our provider logger if available
    public static Logger getWrappedLogger() {
        if (LOGGER != null) {
            return LOGGER;
        }

        return BUKKIT_LOGGER;
    }

    @Override
    public void saveConfig() {
        // We don't use any of the bukkit config writing, as this breaks our config file formatting.
    }

    private void registerListeners(final PluginManager pm) {
        HandlerList.unregisterAll(this);

        if (getSettings().isDebug()) {
            LOGGER.log(Level.INFO, "Registering Listeners");
        }

        if (pluginListener == null) {
            pluginListener = new EssencePluginListener(this);
            confList.add(pluginListener);
        }
        pm.registerEvents(pluginListener, this);

        final EssencePlayerListener playerListener = new EssencePlayerListener(this);
        playerListener.registerEvents();

        final EssenceBlockListener blockListener = new EssenceBlockListener(this);
        pm.registerEvents(blockListener, this);

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.SIGNS)) {
            final SignBlockListener signBlockListener = new SignBlockListener(this);
            pm.registerEvents(signBlockListener, this);

            final SignPlayerListener signPlayerListener = new SignPlayerListener(this);
            pm.registerEvents(signPlayerListener, this);

            final SignEntityListener signEntityListener = new SignEntityListener(this);
            pm.registerEvents(signEntityListener, this);
        }

        final EssenceEntityListener entityListener = new EssenceEntityListener(this);
        pm.registerEvents(entityListener, this);

        final EssenceWorldListener worldListener = new EssenceWorldListener(this);
        pm.registerEvents(worldListener, this);

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.WORLDS)) {
            pm.registerEvents(new dev.essence.core.worlds.WorldSettingsListener(this), this);
        }

        final EssenceServerListener serverListener = new EssenceServerListener(this);
        pm.registerEvents(serverListener, this);

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.SELECTORS)) {
            pm.registerEvents(new NativeSelectors(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.HOLOGRAMS)) {
            pm.registerEvents(new dev.essence.core.holograms.HologramListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.NPCS)) {
            pm.registerEvents(new dev.essence.core.npcs.NpcListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.CHEST_SHOPS)) {
            pm.registerEvents(new dev.essence.core.shops.ChestShopsListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.MARKET)) {
            pm.registerEvents(new dev.essence.core.market.MarketListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.PUNISHMENTS)) {
            pm.registerEvents(new dev.essence.core.punishments.PunishmentMenuListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.MOBSTACK) && this.mobStacker != null) {
            pm.registerEvents(new dev.essence.core.mobstack.MobStackListener(this.mobStacker), this);
            pm.registerEvents(new dev.essence.core.mobstack.SpawnerBlockListener(this), this);
            pm.registerEvents(new dev.essence.core.mobstack.SpawnerUpgradeListener(this), this);
            pm.registerEvents(new dev.essence.core.mobstack.SpawnerDropListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.WARPS)) {
            pm.registerEvents(new dev.essence.core.warps.WarpMenuListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.STATS)) {
            pm.registerEvents(new dev.essence.core.stats.StatsListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.CRATES)) {
            pm.registerEvents(new dev.essence.core.crates.CrateListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.PERWORLD)) {
            pm.registerEvents(new dev.essence.core.perworld.PerWorldListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.PVP)) {
            pm.registerEvents(new dev.essence.core.pvp.PvpListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.ENCHANTS)) {
            pm.registerEvents(new dev.essence.core.enchants.EnchantListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.DEATH)) {
            pm.registerEvents(new dev.essence.core.death.DeathListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.TIMEDRANKS)) {
            pm.registerEvents(new dev.essence.core.timedranks.TimedRanksListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.CHANNELS)) {
            pm.registerEvents(new dev.essence.core.channels.ChannelChatListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.QUESTS)) {
            pm.registerEvents(new dev.essence.core.quests.QuestsListener(this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.ANTICHEAT)) {
            pm.registerEvents(new dev.essence.core.anticheat.AnticheatListener(this), this);
            pm.registerEvents(new dev.essence.core.anticheat.AnticheatStaffMenuListener(this), this);
        }

        // Chat handling used to live in the EssenceChat addon.
        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.CHAT)) {
            if (VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_16_5_R01) && VersionUtil.isPaper() && getSettings().isUsePaperChatEvent()) {
                new dev.essence.core.chat.processing.PaperChatHandler(this).registerListeners(pm);
            } else {
                new dev.essence.core.chat.processing.ChatHandler(this).registerListeners(pm);
            }
        }

        // Build protection used to live in the EssenceAntiBuild addon.
        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.ANTIBUILD)) {
            final dev.essence.core.antibuild.AntiBuild antiBuild = new dev.essence.core.antibuild.AntiBuild(this);
            antiBuild.registerListeners(pm);
        }

        // World protection used to live in the EssenceProtect addon.
        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.PROTECT)) {
            final dev.essence.core.protect.Protect protect = new dev.essence.core.protect.Protect(this);
            protect.registerListeners(pm);
        }

        // Geolocation used to live in the EssenceGeoIP addon.
        if (geoIP != null && this.modules.isEnabled(dev.essence.core.modules.CoreModule.GEOIP)) {
            pm.registerEvents(geoIP, this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.SPAWN)) {
            registerSpawnListeners(pm);
        }

        if (menus == null) {
            menus = new dev.essence.core.gui.MenuManager(this);
        }
        // HandlerList.unregisterAll(this) above drops every listener of this plugin on each
        // reload, so the menu listeners have to be registered again even when the manager
        // itself already exists. Registering them only while the manager was being created
        // left the menus open but deaf after the first /essence reload.
        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.GUI)) {
            pm.registerEvents(new dev.essence.core.gui.MenuListener(menus), this);
            pm.registerEvents(new dev.essence.core.gui.MenuInputListener(menus), this);
            pm.registerEvents(new dev.essence.core.gui.GuiSignListener(menus, this), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.FUN)) {
            pm.registerEvents(tntListener, this);
        }

        if (recipeBookEventProvider != null) {
            pm.registerEvents(recipeBookEventProvider, this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.BOUNTIES)) {
            pm.registerEvents(new BountyListener(this), this);
        }
        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.TRADE)) {
            pm.registerEvents(new dev.essence.core.trade.TradeListener(trades), this);
        }
        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.BOSSBAR)) {
            pm.registerEvents(new dev.essence.core.bossbar.BossBarListener(bossBars), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.HUD) && this.hud != null) {
            pm.registerEvents(new dev.essence.core.hud.HudListener(this.hud), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.JAILS)) {
            jails.resetListener();
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.CLAIMS) && this.claims != null) {
            pm.registerEvents(new dev.essence.core.claims.ClaimListener(this, this.claims), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.BLOCKLOG) && this.blockLog != null) {
            pm.registerEvents(new dev.essence.core.blocklog.BlockLogListener(this, this.blockLog), this);
        }

        if (this.modules.isEnabled(dev.essence.core.modules.CoreModule.VOTING) && this.voting != null) {
            pm.registerEvents(new dev.essence.core.voting.VoteJoinListener(this.voting), this);
        }
    }

    /**
     * Starts or stops the repeating tasks whose module may have been switched on or off.
     *
     * <p>Listeners follow the toggle through {@link #registerListeners(PluginManager)}, which drops every listener of
     * this plugin and re-registers the enabled modules on each reload. A repeating task is handed to the scheduler
     * once, so it has to be started or cancelled here as well, or a module turned off keeps ticking until restart.</p>
     */
    private void applyModuleTasks() {
        if (this.bossBars != null) {
            this.bossBars.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.BOSSBAR));
        }
        if (this.hud != null) {
            this.hud.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.HUD));
        }
        if (this.menus != null) {
            this.menus.setExpiryTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.GUI));
        }
        if (this.backup != null) {
            this.backup.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.BACKUP));
        }
        if (this.holograms != null) {
            this.holograms.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.HOLOGRAMS));
        }
        if (this.npcs != null) {
            this.npcs.setActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.NPCS));
        }
        if (this.auctionHouse != null) {
            this.auctionHouse.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.AUCTION_HOUSE));
        }
        if (this.market != null) {
            this.market.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.MARKET));
        }
        if (this.banks != null) {
            this.banks.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.BANKS));
        }
        if (this.stats != null) {
            this.stats.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.STATS));
        }
        if (this.voting != null) {
            this.voting.setListenerActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.VOTING));
        }
        if (this.cmdStats != null) {
            this.cmdStats.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.CMDSTATS));
        }
        if (this.crates != null) {
            this.crates.setActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.CRATES));
        }
        if (this.events != null) {
            this.events.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.EVENTS));
        }
        if (this.spawnerRunner != null) {
            this.spawnerRunner.setActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.MOBSTACK));
        }
        if (this.spawnerObtaining != null) {
            this.spawnerObtaining.apply(this.modules.isEnabled(dev.essence.core.modules.CoreModule.MOBSTACK));
        }
        if (this.statusApi != null) {
            this.statusApi.setActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.STATUSAPI));
        }
        if (this.taxing != null) {
            this.taxing.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.TAXING));
        }
        if (this.anticheat != null) {
            this.anticheat.setTaskActive(this.modules.isEnabled(dev.essence.core.modules.CoreModule.ANTICHEAT));
        }
    }

    /**
     * Registers the respawn and join spawn handling formerly provided by the EssenceSpawn module.
     * Each listener honours its configured priority, and a priority of 'none' disables it.
     */
    private void registerSpawnListeners(final PluginManager pm) {
        final dev.essence.core.spawn.SpawnListener spawnListener = new dev.essence.core.spawn.SpawnListener(this);

        final EventPriority respawnPriority = getSettings().getRespawnPriority();
        if (respawnPriority != null) {
            pm.registerEvent(PlayerRespawnEvent.class, spawnListener, respawnPriority, (ll, event) ->
                ((dev.essence.core.spawn.SpawnListener) ll).onPlayerRespawn((PlayerRespawnEvent) event), this);
        }

        final EventPriority joinPriority = getSettings().getSpawnJoinPriority();
        if (joinPriority != null) {
            // Listen on AsyncUserDataLoadEvent (fired after the core join flow) so we can reliably tell whether this is
            // a player's first join, instead of using Player#hasPlayedBefore() which doesn't since data is persisted
            // during the configuration phase.
            pm.registerEvent(dev.essence.api.v2.events.AsyncUserDataLoadEvent.class, spawnListener, joinPriority, (ll, event) ->
                ((dev.essence.core.spawn.SpawnListener) ll).onUserDataLoad((dev.essence.api.v2.events.AsyncUserDataLoadEvent) event), this);
        }
    }

    @Override
    public ProviderFactory getProviders() {
        return providerFactory;
    }

    /**
     * Wait for a running backup, but not forever.
     *
     * This was `join()`, which waits with no deadline: a backup whose child process
     * hung stopped the server from shutting down, and the only thing that ended the
     * wait was somebody killing the JVM. Five minutes is long enough for a backup
     * that is merely slow to notice the stop, and short enough that a wedged one is
     * named here and the shutdown goes ahead.
     */
    private void waitForRunningBackup() {
        try {
            getBackup().getTaskLock().get(5, TimeUnit.MINUTES);
        } catch (final TimeoutException ex) {
            LOGGER.log(Level.SEVERE, "A backup was still running five minutes after shutdown was asked for, so the shutdown is going ahead without it. The backup process may still be running.");
        } catch (final InterruptedException ex) {
            Thread.currentThread().interrupt();
            LOGGER.log(Level.SEVERE, "Interrupted while waiting for a running backup; the shutdown is going ahead.", ex);
        } catch (final ExecutionException ex) {
            LOGGER.log(Level.SEVERE, "The running backup failed while shutdown was waiting for it.", ex);
        }
    }

    @Override
    public void onDisable() {
        if (metrics != null) {
            metrics.shutdown();
        }
        if (adventureFacet != null) {
            adventureFacet.close();
        }

        final boolean stopping = TESTING || provider(ServerStateProvider.class).isStopping();
        if (!stopping) {
            LOGGER.log(Level.SEVERE, getAdventureFacet().miniToLegacy(tlLiteral("serverReloading")));
        }

        if (!TESTING) {
            getBackup().setPendingShutdown(true);
        }

        // Both shutdown cleanups hand back what an open window still holds. Trades first, and before the users are
        // shut down, because a trade's items are in the window rather than in a player's inventory.
        if (trades != null) {
            trades.abortAll();
        }
        shutdownUsers(stopping);
        if (menus != null) {
            menus.closeAll();
        }
        cleanupOpenInventories();
        if (!TESTING && getBackup().getTaskLock() != null && !getBackup().getTaskLock().isDone()) {
            LOGGER.log(Level.SEVERE, getAdventureFacet().miniToLegacy(tlLiteral("backupInProgress")));
            waitForRunningBackup();
        }
        if (i18n != null) {
            i18n.onDisable();
        }
        if (geoIP != null) {
            geoIP.onDisable();
        }
        if (backup != null) {
            backup.stopTask();
        }

        if (!TESTING) {
            this.getPermissionsHandler().unregisterContexts();
        }

        Economy.setEss(null);
        Trade.closeLog();
        getUsers().shutdown();

        EssenceConfiguration.shutdownExecutor();
        PasteUtil.shutdownExecutor();
        if (configWatcher != null) {
            configWatcher.stop();
        }
        if (holograms != null) {
            holograms.shutdown();
        }
        if (voting != null) {
            voting.shutdown();
        }
        if (npcs != null) {
            npcs.shutdown();
        }
        if (statusApi != null) {
            statusApi.shutdown();
        }
        if (auctionHouse != null) {
            auctionHouse.shutdown();
        }
        if (market != null) {
            market.shutdown();
        }
        if (banks != null) {
            banks.shutdown();
        }
        if (stats != null) {
            stats.shutdown();
        }
        if (cmdStats != null) {
            cmdStats.shutdown();
        }
        if (hud != null) {
            hud.setTaskActive(false);
        }
        getServer().getScheduler().cancelTasks(this);

        HandlerList.unregisterAll(this);

        // Last, so a failure any step above raised while logging still reaches the queue this flushes; a reporter
        // that was never started closes nothing and throws nothing.
        SentryReporter.shutdown();
    }

    /**
     * Ends every online player's session, one player at a time.
     *
     * <p>A shutdown takes each player's file in turn, so a refusal is logged and the next player is still handled:
     * throwing out of the loop would leave every player after the failing one in the cache, with their logout
     * unrecorded.</p>
     *
     * @param stopping whether the server is going down, so each session is recorded rather than merely ended
     */
    void shutdownUsers(final boolean stopping) {
        for (final User user : getOnlineUsers()) {
            if (user.isVanished()) {
                user.setVanished(false);
                user.sendTl("unvanishedReload");
            }
            if (stopping) {
                user.setLogoutLocation();
                if (!user.isHidden()) {
                    try {
                        user.setLastLogout(System.currentTimeMillis());
                    } catch (final IllegalStateException refused) {
                        // There is no sender to answer during a shutdown, and the players after this one still have to
                        // be ended: say which file refused and carry on.
                        LOGGER.log(Level.WARNING, refused.getMessage(), refused);
                    }
                }
                user.cleanup();
            } else {
                user.stopTransaction();
            }
        }
    }

    @Override
    public void reload() {
        Trade.closeLog();

        if (menus != null) {
            menus.closeAll();
        }
        // One store that throws must not stop the ones behind it: the plugin would be left running a mix of the old
        // and the new files with nothing saying which is which, and the locale refresh below would be skipped too.
        // Each store is reloaded on its own, and the ones that failed are named on the console and to whoever ran the
        // command, so an incomplete reload can never read as a successful one.
        final List<String> failed = new ArrayList<>();
        for (final IConf iConf : confList) {
            try {
                iConf.reloadConfig();
            } catch (final RuntimeException ex) {
                final String store = iConf.getClass().getSimpleName();
                failed.add(store);
                LOGGER.log(Level.SEVERE, AdventureUtil.getAdventureFacet().miniToLegacy(
                        tlLiteral("essenceReloadStoreFailed", store)), ex);
            }
            execTimer.mark("Reload(" + iConf.getClass().getSimpleName() + ")");
        }
        // backup.interval is handed to the scheduler once, so re-reading the store above cannot apply a changed one:
        // the task is told the interval it was given and restarts when the reloaded value differs.
        if (this.backup != null) {
            this.backup.applyReloadedInterval();
        }
        // use-bukkit-permissions picks the permissions backend once, at enable, and the backend it chose is the one
        // that answers: re-reading the store is not enough, so the chosen backend is dropped and picked again here.
        if (this.permissionsHandler != null) {
            this.permissionsHandler.applyReloadedBackend(this.settings.useBukkitPermissions());
        }
        // item-db-type is re-read by the store above, but the database it names was built once at enable: the value
        // cannot take effect without a restart, so the reload says which one it is running instead of letting the
        // edit read as applied.
        this.restartRequiredNote = this.itemDbTypeRestartNote();
        if (this.restartRequiredNote != null) {
            LOGGER.log(Level.WARNING, this.restartRequiredNote);
        }
        // The locale refresh is the last step that can throw before the command descriptions and the listener
        // registration behind it, and neither of those belongs to a store: a bundle that will not load has to leave
        // the rest of the reload standing, and be named where the stores are named instead of aborting the command
        // with nothing said.
        try {
            i18n.updateLocale(settings.getLocale());
        } catch (final RuntimeException ex) {
            failed.add(MESSAGE_BUNDLE);
            LOGGER.log(Level.SEVERE, AdventureUtil.getAdventureFacet().miniToLegacy(
                    tlLiteral("essenceReloadStoreFailed", MESSAGE_BUNDLE)), ex);
        }
        this.reloadFailures = Collections.unmodifiableList(failed);

        for (final String commandName : this.getDescription().getCommands().keySet()) {
            final Command command = this.getCommand(commandName);
            if (command != null) {
                command.setDescription(getAdventureFacet().miniToLegacy(tlLiteral(commandName + "CommandDescription")));
                command.setUsage(getAdventureFacet().miniToLegacy(tlLiteral(commandName + "CommandUsage")));
            }
        }

        this.applyModuleState();
        this.restoreSpawnerHolograms(java.util.Collections.emptyList());

        // The watch list is one of the settings a reload applies, so the watcher is rebuilt from it rather than left
        // as it was: a file added to the list starts being watched, a file taken out stops, and the start replaces the
        // old watch, thread and task instead of adding a second set beside them.
        startConfigWatcher();

        // The worlds the server already had loaded never fired a WorldLoadEvent this plugin could hear, and an edited
        // worlds.yml is only useful once it is in force: apply the record to every loaded world, which is the same call
        // a later load makes. Applying is idempotent and never writes to the file.
        for (final World loaded : getServer().getWorlds()) {
            worlds.apply(loaded);
        }

        initAdventureFacet();

        // config.yml is one of the stores above, so this reload may have changed either crash-reporting switch: start
        // or stop the client now instead of at the next restart. The enable-time reload runs before the plugin is
        // ready and is skipped, because reporting is started once, at the end of enable.
        if (this.startupFinished) {
            this.applySentrySettings();
        }
    }

    /**
     * The stores the last {@link #reload()} could not reload, in the order they were tried.
     *
     * <p>The reload keeps going after a store that throws, so this is how the caller says the reload was incomplete
     * instead of reporting success over stores that still hold their old contents.</p>
     *
     * @return the store names, empty when the last reload applied every one of them
     */
    public List<String> getReloadFailures() {
        return this.reloadFailures;
    }

    /**
     * The line the last {@link #reload()} owed the operator for a value it re-read but could not apply, or null when
     * every value it read is in force.
     *
     * <p>{@code item-db-type} is the setting a reload cannot carry: the store re-reads the key, and the database the
     * key names was built once at enable, so a reload that asks for a different one has applied nothing about it. The
     * command prints this instead of claiming the reload applied everything.</p>
     *
     * @return the sentence, or null when the reload applied every value it read
     */
    public String getRestartRequiredNote() {
        return this.restartRequiredNote;
    }

    /**
     * Builds the sentence a reload owes an operator for an {@code item-db-type} it read and could not apply.
     *
     * @return the sentence, or null when the value the file asks for is the one the server is running
     */
    private String itemDbTypeRestartNote() {
        final String inForce = this.itemDbTypeInForce;
        final String requested = this.settings.getItemDbType();
        if (inForce == null || requested == null || inForce.equalsIgnoreCase(requested)) {
            return null;
        }
        return "item-db-type is read at startup: the server is running '" + inForce + "' and config.yml now asks for '"
                + requested + "'. Restart to switch the item database.";
    }

    /**
     * Re-reads the two crash-reporting switches and starts, stops or leaves alone the reporter for them.
     */
    private void applySentrySettings() {
        if (this.settings == null) {
            return;
        }
        final Settings settingsStore = (Settings) this.settings;
        SentryReporter.configure(this, settingsStore.isSentryEnabled(), settingsStore.getSentryDsn(),
                getDescription().getVersion());
    }

    /**
     * Watches the files config.yml opted into, which starts nothing at all when the list is empty.
     */
    private void startConfigWatcher() {
        if (configWatcher == null) {
            return;
        }
        configWatcher.start(((Settings) this.settings).getWatchedConfigFiles());
    }

    /**
     * Re-reads the module settings that live in {@code config.yml} after that file is swapped by itself.
     *
     * <p>The stores whose settings live in their own file observe the swap through their candidate applier; these
     * modules read the shared settings tree, so a {@code config.yml}-only reload has to call them explicitly.</p>
     */
    private void applyConfigModuleSettings() {
        if (this.statusApi != null) {
            this.statusApi.reloadConfig();
        }
        if (this.holograms != null) {
            this.holograms.applySettingsReload();
        }
    }

    /**
     * Re-renders the stack holograms of registered spawners after every accepted file a reload touched is in force.
     *
     * @param results what the reload did for each file it was asked for
     */
    private void restoreSpawnerHolograms(final List<dev.essence.core.config.reload.ReloadResult> results) {
        if (this.holograms == null || this.spawners == null) {
            return;
        }
        if (!this.modules.isEnabled(dev.essence.core.modules.CoreModule.HOLOGRAMS)
                || !this.modules.isEnabled(dev.essence.core.modules.CoreModule.MOBSTACK)) {
            return;
        }
        for (final dev.essence.core.config.reload.ReloadResult result : results) {
            if (dev.essence.core.holograms.Holograms.FILE_NAME.equals(result.id()) && result.isRefused()) {
                return;
            }
        }
        if (this.holograms.hasUnloadedChanges()) {
            return;
        }
        this.spawners.syncHolograms();
    }

    /**
     * Re-registers the listeners and applies the module task switches after the module toggles may have changed.
     */
    private void applyModuleState() {
        final PluginManager pm = getServer().getPluginManager();
        registerListeners(pm);
        // The server swallows a listener's failure after logging it, so the reporting executor is the only place that
        // sees it. It re-registers the same listeners with the same settings and calls the original executor.
        SentryReporter.wrapListeners(this);
        releaseDisabledCommands();
        applyModuleTasks();
    }

    /**
     * Drops every command class whose module is switched off from the loaded-command map.
     *
     * <p>A command is loaded the first time it runs, so a module turned off after a player used one of its commands
     * would otherwise keep that command registered until the next restart. The dispatcher already refuses it; this
     * removes it from the map the help list and tab completion read too.</p>
     */
    private void releaseDisabledCommands() {
        this.commandMap.keySet().removeIf(name -> !this.modules.isCommandEnabled(name));
    }

    /**
     * Registers the files {@code /essence reload <file>} accepts, each with the store that reads it and the rule that
     * refuses it, so a reload never swaps a file the store itself could not use.
     */
    private void registerReloadTargets() {
        // The settings field is typed as the legacy interface, which predates the candidate reader and cannot grow a
        // method without breaking every plugin compiled against it.
        final Settings settingsStore = (Settings) this.settings;
        configReload.register("config.yml", settingsStore::readCandidate, candidate -> {
            final java.util.Set<String> modulesBefore = this.modules.enabledIds();
            final dev.essence.core.config.reload.ChangeCounts counts = settingsStore.applyCandidate(candidate);
            // A '/essence reload config.yml' has to move the crash reporter too, or an admin who edits only this file
            // waits for a restart to start or stop it.
            this.applySentrySettings();
            this.applyConfigModuleSettings();
            if (!modulesBefore.equals(this.modules.enabledIds())) {
                this.applyModuleState();
                // The listener sweep above drops the adventure audience provider's join tracker, so rebuild the
                // facet to restore it for players who join after this reload.
                this.initAdventureFacet();
            } else {
                this.applyModuleTasks();
            }
            return counts;
        }, settingsStore::problemsIn);
        // The stores whose maps are published as one snapshot, in the order the swap slice converts them.
        configReload.register("warn.yml", warnings::readCandidate, warnings::applyCandidate);
        configReload.register("bounties.yml", bounties::readCandidate, bounties::applyCandidate);
        configReload.register("bossbars.yml", bossBars::readCandidate, bossBars::applyCandidate);
        configReload.register("hud.yml", hud::readCandidate, hud::applyCandidate);
        configReload.register("holograms.yml", holograms::readCandidate, holograms::applyCandidate);
        configReload.register("npcs.yml", npcs::readCandidate, npcs::applyCandidate);
        configReload.register("auction-house.yml", auctionHouse::readCandidate, auctionHouse::applyCandidate);
        configReload.register("market.yml", market::readCandidate, market::applyCandidate);
        configReload.register("punishments.yml", punishments::readCandidate, punishments::applyCandidate);
        configReload.register("spawners.yml", spawners::readCandidate, spawners::applyCandidate);

        configReload.register("banks.yml", banks::readCandidate, banks::applyCandidate);
        configReload.register("stats.yml", stats::readCandidate, stats::applyCandidate);
        configReload.register("chest-shops.yml", chestShops::readCandidate, chestShops::applyCandidate);
        configReload.register("rewards.yml", rewards::readCandidate, rewards::applyCandidate);
        configReload.register("claims.yml", claims::readCandidate, claims::applyCandidate);
        configReload.register("crates.yml", crates::readCandidate, crates::applyCandidate);
        configReload.register("events.yml", events::readCandidate, events::applyCandidate);
        configReload.register("perworld.yml", worldSpawns::readCandidate, worldSpawns::applyCandidate);
        configReload.register("pvp.yml", pvp::readCandidate, pvp::applyCandidate);
        configReload.register("enchants.yml", enchants::readCandidate, enchants::applyCandidate);
        configReload.register("items.yml", itemFactory::readCandidate, itemFactory::applyCandidate);
        configReload.register("deaths.yml", deaths::readCandidate, deaths::applyCandidate);
        configReload.register("reports.yml", reports::readCandidate, reports::applyCandidate);
        configReload.register("tickets.yml", tickets::readCandidate, tickets::applyCandidate);
        configReload.register("taxing.yml", taxing::readCandidate, taxing::applyCandidate);
        configReload.register("timedranks.yml", timedRanks::readCandidate, timedRanks::applyCandidate);
        configReload.register("blocklog.yml", blockLog::readCandidate, blockLog::applyCandidate);
        configReload.register("cmdstats.yml", cmdStats::readCandidate, cmdStats::applyCandidate);
        configReload.register("quests.yml", quests::readCandidate, quests::applyCandidate);
        configReload.register("jail.yml", jails::readCandidate, jails::applyCandidate);
        configReload.register("tpr.yml", randomTeleport::readCandidate, randomTeleport::applyCandidate);
        configReload.register("worth.yml", worth::readCandidate, worth::applyCandidate);
        configReload.register("kits.yml", kits::readCandidate, kits::applyCandidate, kits::problemsIn);
        configReload.register("warps", warps::readCandidate, warps::applyCandidate);
        configReload.register("worlds.yml", worlds::readCandidate, worlds::applyCandidate);
        configReload.register("messages", i18n::readCandidate, i18n::applyCandidate);
        configReload.register("homes", homesReload::readCandidate, homesReload::applyCandidate);
    }

    private void initAdventureFacet() {
        if (adventureFacet != null) {
            adventureFacet.close();
        }

        // Paper only started bundling a modern enough native Adventure (with the MiniMessage TagResolver API)
        // in 1.18.2, so older versions must continue using our bundled Adventure via the Spigot facet.
        if (VersionUtil.isPaper() && VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_18_2_R01)) {
            adventureFacet = new PaperAdventureFacet(getSettings() != null ? getSettings().getPrimaryColor() : null, getSettings() != null ? getSettings().getSecondaryColor() : null);
        } else {
            adventureFacet = new SpigotAdventureFacet(this);
        }

        AdventureUtil.setAdventureFacet(adventureFacet);
    }

    private IEssenceCommand loadCommand(final String path, final String name, final IEssenceModule module, final ClassLoader classLoader) throws Exception {
        if (commandMap.containsKey(name)) {
            return commandMap.get(name);
        }
        final IEssenceCommand cmd = (IEssenceCommand) classLoader.loadClass(path + name).getDeclaredConstructor().newInstance();
        cmd.setEssence(this);
        cmd.setEssenceModule(module);
        commandMap.put(name, cmd);
        return cmd;
    }

    public Map<String, IEssenceCommand> getCommandMap() {
        return commandMap;
    }

    @Override
    public List<String> onTabComplete(final CommandSender sender, final Command command, final String commandLabel, final String[] args) {
        return onTabCompleteEssence(sender, command, commandLabel, args, Essence.class.getClassLoader(),
            "dev.essence.core.commands.Command", "essence.", null);
    }

    @Override
    public List<String> onTabCompleteEssence(final CommandSender cSender, final Command command, final String commandLabel, final String[] args,
                                                final ClassLoader classLoader, final String commandPath, final String permissionPrefix,
                                                final IEssenceModule module) {
        if (!this.modules.isCommandEnabled(command.getName())) {
            return Collections.emptyList();
        }
        if (!getSettings().isCommandOverridden(command.getName()) && (!commandLabel.startsWith("e") || commandLabel.equalsIgnoreCase(command.getName()))) {
            final Command pc = alternativeCommandsHandler.getAlternative(commandLabel);
            if (pc instanceof PluginCommand) {
                try {
                    final TabCompleter completer = ((PluginCommand) pc).getTabCompleter();
                    if (completer != null) {
                        return completer.onTabComplete(cSender, command, commandLabel, args);
                    }
                } catch (final Exception ex) {
                    LOGGER.log(Level.SEVERE, ex.getMessage(), ex);
                }
            }
        }

        try {
            // Note: The tab completer is always a player, even when tab-completing in a command block
            User user = null;
            if (cSender instanceof Player) {
                user = getUser((Player) cSender);
            }

            final CommandSource sender = new CommandSource(this, cSender);

            // Check for disabled commands
            if (getSettings().isCommandDisabled(commandLabel)) {
                // Essence fixes upstream #6242: vanilla's completer rewrites a
                // selector being typed (e.g. "@e[ty") into "type=" when passed
                // a non-selector argument list. Let Bukkit handle that case.
                for (final String arg : args) {
                    if (arg.startsWith("@")) {
                        return Collections.emptyList();
                    }
                }
                final KnownCommandsProvider knownCommandsProvider = provider(KnownCommandsProvider.class);
                final Command newCmd = knownCommandsProvider == null ? null : knownCommandsProvider.getKnownCommands().get(commandLabel);
                if (newCmd != null && (!(newCmd instanceof PluginIdentifiableCommand) || ((PluginIdentifiableCommand) newCmd).getPlugin() != this)) {
                    return newCmd.tabComplete(cSender, commandLabel, args);
                }
                return Collections.emptyList();
            }

            final IEssenceCommand cmd;
            try {
                cmd = loadCommand(commandPath, command.getName(), module, classLoader);
            } catch (final Exception ex) {
                sender.sendTl("commandNotLoaded", commandLabel);
                LOGGER.log(Level.SEVERE, getAdventureFacet().miniToLegacy(tlLiteral("commandNotLoaded", commandLabel)), ex);
                return Collections.emptyList();
            }

            // Check authorization
            if (user != null && !user.isAuthorized(cmd, permissionPrefix)) {
                return Collections.emptyList();
            }

            if (user != null && user.isJailed() && !user.isAuthorized(cmd, "essence.jail.allow.")) {
                return Collections.emptyList();
            }

            // Run the command
            try {
                if (user == null) {
                    return cmd.tabComplete(getServer(), sender, commandLabel, command, args);
                } else {
                    return cmd.tabComplete(getServer(), user, commandLabel, command, args);
                }
            } catch (final Exception ex) {
                showError(sender, ex, commandLabel);
                // Tab completion shouldn't fail
                LOGGER.log(Level.SEVERE, getAdventureFacet().miniToLegacy(tlLiteral("commandFailed", commandLabel)), ex);
                return Collections.emptyList();
            }
        } catch (final Throwable ex) {
            LOGGER.log(Level.SEVERE, getAdventureFacet().miniToLegacy(tlLiteral("commandFailed", commandLabel)), ex);
            SentryReporter.capture(ex, "tabcomplete:" + commandLabel);
            return Collections.emptyList();
        }
    }

    @Override
    public boolean onCommand(final CommandSender sender, final Command command, final String commandLabel, final String[] args) {
        metrics.markCommand(command.getName(), true);
        return onCommandEssence(sender, command, commandLabel, args, Essence.class.getClassLoader(), "dev.essence.core.commands.Command", "essence.", null);
    }

    @Override
    public boolean onCommandEssence(final CommandSender cSender, final Command command, final String commandLabel, final String[] args, final ClassLoader classLoader, final String commandPath, final String permissionPrefix, final IEssenceModule module) {
        if (!this.modules.isCommandEnabled(command.getName())) {
            new CommandSource(this, cSender).sendTl("commandDisabled", commandLabel);
            return true;
        }
        // Allow plugins to override the command via onCommand
        if (!getSettings().isCommandOverridden(command.getName()) && (!commandLabel.startsWith("e") || commandLabel.equalsIgnoreCase(command.getName()))) {
            if (getSettings().isDebug()) {
                LOGGER.log(Level.INFO, "Searching for alternative to: " + commandLabel);
            }
            final Command pc = alternativeCommandsHandler.getAlternative(commandLabel);
            if (pc != null) {
                alternativeCommandsHandler.executed(commandLabel, pc);
                try {
                    pc.execute(cSender, commandLabel, args);
                } catch (final Exception ex) {
                    LOGGER.log(Level.SEVERE, ex.getMessage(), ex);
                    if (cSender instanceof Player) {
                        final PlayerLocaleProvider localeProvider = provider(PlayerLocaleProvider.class);
                        final String miniMessageStr = tlLocale(I18n.getLocale(localeProvider.getLocale((Player) cSender)), "internalError");
                        getAdventureFacet().send(cSender, getAdventureFacet().deserializeMiniMessage(miniMessageStr));
                    } else {
                        cSender.sendMessage(tlLiteral("internalError"));
                    }
                }
                return true;
            }
        }

        try {

            User user = null;
            Block bSenderBlock = null;
            if (cSender instanceof Player) {
                user = getUser((Player) cSender);
            } else if (cSender instanceof BlockCommandSender) {
                final BlockCommandSender bsender = (BlockCommandSender) cSender;
                bSenderBlock = bsender.getBlock();
            }

            if (bSenderBlock != null) {
                if (getSettings().logCommandBlockCommands()) {
                    LOGGER.log(Level.INFO, "CommandBlock at " + bSenderBlock.getX() + "," + bSenderBlock.getY() + "," + bSenderBlock.getZ() + " issued server command: /" + commandLabel + " " + EssenceCommand.getFinalArg(args, 0));
                }
            } else if (user == null) {
                if (getSettings().logConsoleCommands()) {
                    LOGGER.log(Level.INFO, cSender.getName()+ " issued server command: /" + commandLabel + " " + EssenceCommand.getFinalArg(args, 0));
                }
            }

            final CommandSource sender = new CommandSource(this, cSender);

            // New mail notification
            if (user != null && !getSettings().isCommandDisabled("mail") && !command.getName().equals("mail") && user.isAuthorized("essence.mail")) {
                user.notifyOfMail();
            }

            //Print version even if admin command is not available #easteregg
            if (commandLabel.equalsIgnoreCase("essversion")) {
                sender.sendMessage("This server is running Essence " + getDescription().getVersion());
                return true;
            }

            // Check for disabled commands
            if (getSettings().isCommandDisabled(commandLabel)) {
                final KnownCommandsProvider knownCommandsProvider = provider(KnownCommandsProvider.class);
                final Command newCmd = knownCommandsProvider == null ? null : knownCommandsProvider.getKnownCommands().get(commandLabel);
                if (newCmd != null && (!(newCmd instanceof PluginIdentifiableCommand) || !isEssencePlugin(((PluginIdentifiableCommand) newCmd).getPlugin()))) {
                    return newCmd.execute(cSender, commandLabel, args);
                }
                sender.sendTl("commandDisabled", commandLabel);
                return true;
            }

            final IEssenceCommand cmd;
            try {
                cmd = loadCommand(commandPath, command.getName(), module, classLoader);
            } catch (final Exception ex) {
                sender.sendTl("commandNotLoaded", commandLabel);
                LOGGER.log(Level.SEVERE, getAdventureFacet().miniToLegacy(tlLiteral("commandNotLoaded", commandLabel)), ex);
                return true;
            }

            // Check authorization
            if (user != null && !user.isAuthorized(cmd, permissionPrefix)) {
                LOGGER.log(Level.INFO, getAdventureFacet().miniToLegacy(tlLiteral("deniedAccessCommand", user.getName())));
                user.sendTl("noPerm", user.getPermissionNode(cmd, permissionPrefix));
                return true;
            }

            if (user != null && user.isJailed() && !user.isAuthorized(cmd, "essence.jail.allow.")) {
                if (user.getJailTimeout() > 0) {
                    user.sendTl("playerJailedFor", user.getName(), user.getFormattedJailTime());
                } else {
                    user.sendTl("jailMessage");
                }
                return true;
            }

            if (this.cmdStats != null) {
                this.cmdStats.record(command.getName(), user == null ? null : user.getUUID());
            }

            // Run the command
            try {
                if (user == null) {
                    cmd.run(getServer(), sender, commandLabel, command, args);
                } else {
                    cmd.run(getServer(), user, commandLabel, command, args);
                }
                return true;
            } catch (final NoChargeException | QuietAbortException ex) {
                return true;
            } catch (final NotEnoughArgumentsException ex) {
                if (getSettings().isVerboseCommandUsages() && !cmd.getUsageStrings().isEmpty()) {
                    sender.sendTl("commandHelpLine1", commandLabel);
                    String description = command.getDescription();
                    if (I18n.hasKey(command.getName() + "CommandDescription")) {
                        description = sender.tl(command.getName() + "CommandDescription");
                    }
                    sender.sendTl("commandHelpLine2", description);
                    sender.sendTl("commandHelpLine3");
                    for (Map.Entry<String, String> usage : cmd.getUsageStrings().entrySet()) {
                        sender.sendTl("commandHelpLineUsage", AdventureUtil.parsed(usage.getKey().replace("<command>", commandLabel)), AdventureUtil.parsed(sender.tl(usage.getValue())));
                    }
                } else {
                    sender.sendMessage(command.getDescription());
                    sender.sendMessage(command.getUsage().replace("<command>", commandLabel));
                }
                if (!ex.getMessage().isEmpty()) {
                    sender.sendComponent(getAdventureFacet().deserializeMiniMessage(ex.getMessage()));
                }
                if (ex.getCause() != null && settings.isDebug()) {
                    ex.getCause().printStackTrace();
                }
                return true;
            } catch (final Exception ex) {
                showError(sender, ex, commandLabel);
                if (settings.isDebug()) {
                    ex.printStackTrace();
                }
                return true;
            }
        } catch (final Throwable ex) {
            LOGGER.log(Level.SEVERE, getAdventureFacet().miniToLegacy(tlLiteral("commandFailed", commandLabel)), ex);
            SentryReporter.capture(ex, "command:" + commandLabel);
            return true;
        }
    }

    private boolean isEssencePlugin(Plugin plugin) {
        return plugin.getDescription().getMain().contains("dev.essence.core") || plugin.getDescription().getMain().contains("dev.essence");
    }

    /**
     * Closes the three views that hold no property of their own.
     *
     * <p>Trade windows are not one of these: their items belong to the players, so
     * {@link dev.essence.core.trade.TradeManager#abortAll()} hands them back earlier in {@link #onDisable()}.</p>
     */
    public void cleanupOpenInventories() {
        final InventoryViewProvider provider = provider(InventoryViewProvider.class);
        for (final User user : getOnlineUsers()) {
            if (user.isRecipeSee()) {
                final InventoryView view = user.getBase().getOpenInventory();

                provider.getTopInventory(view).clear();
                provider.close(view);
                user.setRecipeSee(false);
            }
            if (user.isInvSee() || user.isEnderSee()) {
                provider.close(user.getBase().getOpenInventory());
                user.setInvSee(false);
                user.setEnderSee(false);
            }
        }
    }

    @Override
    public void showError(final CommandSource sender, final Throwable exception, final String commandLabel) {
        if (exception instanceof TranslatableException) {
            final TranslatableException translatable = (TranslatableException) exception;
            if ("errorWithMessage".equals(translatable.getTlKey())) {
                // errorWithMessage is the prefix this method adds for every other key, so a caller that threw with it
                // had its message rendered into that prefix and then prefixed again: players read "Error: Error: ...".
                // Answer with the caller's own argument and let the key supply the one prefix.
                sender.sendTl("errorWithMessage", translatable.getArgs());
            } else {
                sender.sendTl("errorWithMessage", AdventureUtil.parsed(sender.tl(translatable.getTlKey(), translatable.getArgs())));
            }
            if (getSettings().isDebug()) {
                LOGGER.log(Level.INFO, getAdventureFacet().miniToLegacy(tlLiteral("errorCallingCommand", commandLabel)), exception);
            }
            return;
        }

        LOGGER.log(Level.WARNING, getAdventureFacet().miniToLegacy(tlLiteral("errorCallingCommand", commandLabel)), exception);
        SentryReporter.capture(exception, "command:" + commandLabel);
        final String usage = isArgumentParseFailure(exception) ? getUsageLine(commandLabel) : null;
        if (usage == null) {
            sender.sendTl("internalError");
        } else {
            sender.sendMessage(usage);
        }
    }

    /**
     * Whether the command rejected an argument it never parsed, such as {@code /tppos abc 64 10}.
     *
     * @param exception the throwable the command failed with
     * @return true when a number in the arguments failed to parse
     */
    private static boolean isArgumentParseFailure(final Throwable exception) {
        Throwable cause = exception;
        for (int depth = 0; cause != null && depth < 16; depth++) {
            if (cause instanceof NumberFormatException) {
                return true;
            }
            cause = cause.getCause() == cause ? null : cause.getCause();
        }
        return false;
    }

    /**
     * The usage line Bukkit declared for a command, as the next step for a player whose arguments did not parse.
     *
     * @param commandLabel the label the command was run with
     * @return the usage line, or null when the command has none
     */
    private String getUsageLine(final String commandLabel) {
        final PluginCommand command = getServer().getPluginCommand(commandLabel);
        if (command == null) {
            return null;
        }
        final String usage = command.getUsage();
        if (usage == null || usage.isEmpty()) {
            return null;
        }
        return usage.replace("<command>", commandLabel);
    }

    @Override
    public BukkitScheduler getScheduler() {
        return this.getServer().getScheduler();
    }

    @Override
    public List<Player> getJailedPlayers() {
        return getUsers().getAllUserUUIDs().stream().map(this::getUser).filter(Objects::nonNull).filter(User::isJailed).map(User::getBase).filter(Objects::nonNull).collect(Collectors.toList());
    }

    @Override
    public IJails getJails() {
        return jails;
    }

    @Override
    public Worlds getWorlds() {
        return worlds;
    }

    public dev.essence.core.config.GuiConfig getGuiConfig() {
        return guiConfig;
    }

    public dev.essence.core.gui.MenuManager getMenus() {
        return menus;
    }

    public Warnings getWarnings() {
        return warnings;
    }

    public Bounties getBounties() {
        return bounties;
    }

    public dev.essence.core.trade.TradeManager getTrades() {
        return trades;
    }

    /**
     * The hologram store: the floating-text definitions in {@code holograms.yml} and the stands rendering them.
     *
     * @return the store
     */
    public dev.essence.core.holograms.Holograms getHolograms() {
        return this.holograms;
    }

    /**
     * The NPC store: the NPC definitions in {@code npcs.yml} and the entities they spawn.
     *
     * @return the store
     */
    public dev.essence.core.npcs.Npcs getNpcs() {
        return this.npcs;
    }

    /**
     * The auction-house store: the listings in {@code auction-house.yml} and the items waiting to be claimed.
     *
     * @return the store
     */
    public dev.essence.core.auction.AuctionHouse getAuctionHouse() {
        return this.auctionHouse;
    }

    /**
     * The player market: the listings in {@code market.yml}, their claim boxes and the sale settlement.
     *
     * @return the store
     */
    public dev.essence.core.market.Market getMarket() {
        return this.market;
    }

    /**
     * The timed ranks store: the rank definitions and per-player grants in {@code timedranks.yml}.
     *
     * @return the store
     */
    public dev.essence.core.timedranks.TimedRanks getTimedRanks() {
        return this.timedRanks;
    }

    /**
     * The random events store: the event definitions and settings in {@code events.yml} and their scheduler.
     *
     * @return the store
     */
    public dev.essence.core.events.Events getEvents() {
        return this.events;
    }

    /**
     * The punishment store: the history and templates in {@code punishments.yml}.
     *
     * @return the store
     */
    public dev.essence.core.punishments.Punishments getPunishments() {
        return this.punishments;
    }

    /**
     * The per-world spawn store: each world's spawn point in {@code perworld.yml}.
     *
     * @return the store
     */
    public dev.essence.core.perworld.WorldSpawns getWorldSpawns() {
        return this.worldSpawns;
    }

    /**
     * The custom spawner store: the spawners in {@code spawners.yml}.
     *
     * @return the store
     */
    public dev.essence.core.mobstack.Spawners getSpawners() {
        return this.spawners;
    }

    /**
     * The spawner upgrade purchases: tier prices and the charges they make.
     *
     * @return the upgrades service
     */
    public dev.essence.core.mobstack.SpawnerUpgrades getUpgrades() {
        return this.upgrades;
    }

    /**
     * The stacker that merges same-type mobs under one counted name.
     *
     * @return the stacker
     */
    public dev.essence.core.mobstack.MobStacker getMobStacker() {
        return this.mobStacker;
    }

    /**
     * The task that spawns from the custom spawners.
     *
     * @return the runner
     */
    public dev.essence.core.mobstack.SpawnerRunner getSpawnerRunner() {
        return this.spawnerRunner;
    }

    /**
     * The spawner obtaining settings: its recipe, its shop price and its item builder.
     *
     * @return the obtaining settings
     */
    public dev.essence.core.mobstack.SpawnerObtaining getSpawnerObtaining() {
        return this.spawnerObtaining;
    }

    /**
     * The bank store: the secondary currencies and every wallet, in {@code banks.yml}.
     *
     * @return the store
     */
    public dev.essence.core.banks.Banks getBanks() {
        return this.banks;
    }

    /**
     * The PvP store: the default state and the per-world toggles in {@code pvp.yml}.
     *
     * @return the store
     */
    public dev.essence.core.pvp.Pvp getPvp() {
        return this.pvp;
    }

    /**
     * The statistics store: the per-player counters in {@code stats.yml}, their sessions and the leaderboards.
     *
     * @return the store
     */
    public dev.essence.core.stats.Stats getStats() {
        return this.stats;
    }

    /**
     * The command-usage store: the per-command and per-player counts in {@code cmdstats.yml}.
     *
     * @return the store
     */
    public dev.essence.core.cmdstats.CmdStats getCmdStats() {
        return this.cmdStats;
    }

    /**
     * The chest-shop store: the shops in {@code chest-shops.yml} and which chests they sit on.
     *
     * @return the store
     */
    public dev.essence.core.shops.ChestShops getChestShops() {
        return this.chestShops;
    }

    /**
     * The reward store: daily-login streaks and vote counts in {@code rewards.yml}.
     *
     * @return the store
     */
    public dev.essence.core.rewards.Rewards getRewards() {
        return this.rewards;
    }

    /**
     * The voting store: the configured sites and every recorded vote in {@code votes.yml}.
     *
     * @return the store
     */
    public dev.essence.core.voting.Voting getVoting() {
        return this.voting;
    }

    /**
     * The claim store: protected cuboids, their trust lists and sale prices in {@code claims.yml}.
     *
     * @return the store
     */
    public dev.essence.core.claims.Claims getClaims() {
        return this.claims;
    }

    /**
     * The report store: every {@code /report} and what staff did with it, in {@code reports.yml}.
     *
     * @return the store
     */
    public dev.essence.core.reports.Reports getReports() {
        return this.reports;
    }

    /**
     * The staff ticket store: every {@code /ticket} and what staff did with it, in {@code tickets.yml}.
     *
     * @return the store
     */
    public dev.essence.core.tickets.Tickets getTickets() {
        return this.tickets;
    }

    /**
     * The scheduled tax and payout run: the last run recorded in {@code taxing.yml} and the amounts from
     * {@code config.yml}.
     *
     * @return the store
     */
    public dev.essence.core.taxing.Taxing getTaxing() {
        return this.taxing;
    }

    /**
     * The anti-cheat module: the detected plugin hooks, freeze state and staff screen.
     *
     * @return the service
     */
    public dev.essence.core.anticheat.Anticheat getAnticheat() {
        return this.anticheat;
    }

    /**
     * The block-change log: place and break entries in {@code blocklog.yml}.
     *
     * @return the store
     */
    public dev.essence.core.blocklog.BlockLog getBlockLog() {
        return this.blockLog;
    }

    /**
     * The crate store: crate definitions, loot tables and bound crate blocks in {@code crates.yml}.
     *
     * @return the store
     */
    public dev.essence.core.crates.Crates getCrates() {
        return this.crates;
    }

    /**
     * The enchantment store: custom enchantment definitions in {@code enchants.yml}.
     *
     * @return the store
     */
    public dev.essence.core.enchants.Enchants getEnchants() {
        return this.enchants;
    }

    /**
     * The item template store: named templates in {@code items.yml}.
     *
     * @return the store
     */
    public dev.essence.core.itemfactory.ItemFactory getItemFactory() {
        return this.itemFactory;
    }

    /**
     * The death store: corpses and death bans in {@code deaths.yml}.
     *
     * @return the store
     */
    public dev.essence.core.death.Deaths getDeaths() {
        return this.deaths;
    }

    /**
     * The quest store: definitions from {@code quests.yml} and each player's progress in {@code quest-data.yml}.
     *
     * @return the store
     */
    public dev.essence.core.quests.Quests getQuests() {
        return this.quests;
    }

    /**
     * The status API store: the read-only HTTP server configured by {@code statusapi} in config.yml.
     *
     * @return the store
     */
    public dev.essence.core.statusapi.StatusApi getStatusApi() {
        return this.statusApi;
    }

    public dev.essence.core.bossbar.BossBars getBossBars() {
        return bossBars;
    }

    /**
     * The HUD store: the per-player scoreboard, boss bar and tab list layout in {@code hud.yml}.
     *
     * @return the store
     */
    public dev.essence.core.hud.Hud getHud() {
        return this.hud;
    }

    @Override
    public Warps getWarps() {
        return warps;
    }

    @Override
    public Worth getWorth() {
        return worth;
    }

    @Override
    public Backup getBackup() {
        return backup;
    }

    @Override
    public Kits getKits() {
        return kits;
    }

    @Override
    public RandomTeleport getRandomTeleport() {
        return randomTeleport;
    }

    @Override
    public UpdateChecker getUpdateChecker() {
        return updateChecker;
    }

    /**
     * The anonymous analytics layer.
     *
     * @return the metrics wrapper, or null before startup
     */
    public MetricsWrapper getMetrics() {
        return metrics;
    }

    /**
     * The bundled GeoIP listener.
     *
     * @return the listener, or null when it failed to load
     */
    public dev.essence.core.geoip.GeoIPListener getGeoIP() {
        return geoIP;
    }

    @Deprecated
    @Override
    public User getUser(final Object base) {
        if (base instanceof Player) {
            return getUser((Player) base);
        }
        if (base instanceof org.bukkit.OfflinePlayer) {
            return getUser(((org.bukkit.OfflinePlayer) base).getUniqueId());
        }
        if (base instanceof UUID) {
            return getUser((UUID) base);
        }
        if (base instanceof String) {
            return getOfflineUser((String) base);
        }
        return null;
    }

    //This will return null if there is not a match.
    @Override
    public User getUser(final String base) {
        return getOfflineUser(base);
    }

    //This will return null if there is not a match.
    @Override
    public User getUser(final UUID base) {
        return userMap.getUser(base);
    }

    //This will return null if there is not a match.
    @Override
    public User getOfflineUser(final String name) {
        return userMap.getUser(name);
    }

    @Override
    public User matchUser(final Server server, final User sourceUser, final String searchTerm, final Boolean getHidden, final boolean getOffline) throws PlayerNotFoundException {
        final User user;
        Player exPlayer;

        if (sourceUser != null && (searchTerm.equals("@p") || searchTerm.equals("@s"))) {
            return sourceUser;
        }

        try {
            exPlayer = server.getPlayer(UUID.fromString(searchTerm));
        } catch (final IllegalArgumentException ex) {
            // Prefer exact online name match first always
            if (getOffline) {
                // When offline lookups are allowed, do not pick partial online matches here; allow exact offline match later
                exPlayer = server.getPlayerExact(searchTerm);
            } else {
                exPlayer = server.getPlayerExact(searchTerm);
                if (exPlayer == null) {
                    // Only consider partial/prefix online match when not explicitly doing an offline-capable lookup
                    exPlayer = server.getPlayer(searchTerm);
                }
            }
        }

        if (exPlayer != null) {
            user = getUser(exPlayer);
        } else {
            user = getUser(searchTerm);
        }

        if (user != null) {
            if (!getOffline && !user.getBase().isOnline()) {
                throw new PlayerNotFoundException();
            }

            if (getHidden || canInteractWith(sourceUser, user)) {
                return user;
            } else { // not looking for hidden and cannot interact (i.e is hidden)
                if (getOffline && user.getName().equalsIgnoreCase(searchTerm)) { // if looking for offline and got an exact match
                    return user;
                }
            }
            throw new PlayerNotFoundException();
        }
        final List<Player> matches = server.matchPlayer(searchTerm);

        if (matches.isEmpty()) {
            final String matchText = searchTerm.toLowerCase(Locale.ENGLISH);
            for (final User userMatch : getOnlineUsers()) {
                if (getHidden || canInteractWith(sourceUser, userMatch)) {
                    final String displayName = FormatUtil.stripFormat(userMatch.getDisplayName()).toLowerCase(Locale.ENGLISH);
                    if (displayName.contains(matchText)) {
                        return userMatch;
                    }
                }
            }
        } else {
            // Prefer exact username match among the matched players
            for (final Player player : matches) {
                if (player.getName().equalsIgnoreCase(searchTerm)) {
                    final User userMatch = getUser(player);
                    if (getHidden || canInteractWith(sourceUser, userMatch)) {
                        return userMatch;
                    }
                }
            }
            // Then prefer display name/prefix match as before
            for (final Player player : matches) {
                final User userMatch = getUser(player);
                if (userMatch.getDisplayName().startsWith(searchTerm) && (getHidden || canInteractWith(sourceUser, userMatch))) {
                    return userMatch;
                }
            }
            final User userMatch = getUser(matches.get(0));
            if (getHidden || canInteractWith(sourceUser, userMatch)) {
                return userMatch;
            }
        }
        throw new PlayerNotFoundException();
    }

    @Override
    public boolean canInteractWith(final CommandSource interactor, final User interactee) {
        if (interactor == null) {
            return !interactee.isHidden();
        }

        if (interactor.isPlayer()) {
            return canInteractWith(getUser(interactor.getPlayer()), interactee);
        }

        return true; // console
    }

    @Override
    public boolean canInteractWith(final User interactor, final User interactee) {
        if (interactor == null) {
            return !interactee.isHidden();
        }

        if (interactor.equals(interactee)) {
            return true;
        }

        return !interactee.isHiddenFrom(interactor.getBase());
    }

    //This will create a new user if there is not a match.
    @Override
    public User getUser(final Player base) {
        if (base == null) {
            return null;
        }

        if (userMap == null) {
            LOGGER.log(Level.WARNING, "Essence userMap not initialized");
            return null;
        }

        final User user = userMap.getUser(base);

        if (base.getClass() != UUIDPlayer.class || user.getBase() == null) {
            user.update(base);
        }
        return user;
    }

    private void handleCrash(final Throwable exception) {
        final PluginManager pm = getServer().getPluginManager();
        getWrappedLogger().log(Level.SEVERE, exception.toString(), exception);
        pm.registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.LOW)
            public void onPlayerJoin(final PlayerJoinEvent event) {
                event.getPlayer().sendMessage("Essence failed to load, read the log file.");
            }
        }, this);
        for (final Player player : getOnlinePlayers()) {
            player.sendMessage("Essence failed to load, read the log file.");
        }
        this.setEnabled(false);
    }

    @Override
    public World getWorld(final String name) {
        if (name.matches("[0-9]+")) {
            final int worldId = worldIndex(name);
            if (worldId >= 0 && worldId < getServer().getWorlds().size()) {
                return getServer().getWorlds().get(worldId);
            }
        }
        return getServer().getWorld(name);
    }

    /**
     * Reads the world index an all-digit argument asks for, or {@code -1} when the argument is a number no world index
     * can be. A digit string past {@link Integer#MAX_VALUE} is a bad world argument like any other and must resolve to
     * no world rather than throw out of the lookup.
     */
    private static int worldIndex(final String digits) {
        try {
            return Integer.parseInt(digits);
        } catch (final NumberFormatException tooLarge) {
            return -1;
        }
    }

    @Override
    public void addReloadListener(final IConf listener) {
        confList.add(listener);
    }

    @Override
    public int broadcastMessage(final String message) {
        return broadcastMessage(null, null, message, true, null);
    }

    @Override
    public int broadcastMessage(final IUser sender, final String message) {
        return broadcastMessage(sender, null, message, false, null);
    }

    @Override
    public int broadcastMessage(final IUser sender, final String message, final Predicate<IUser> shouldExclude) {
        return broadcastMessage(sender, null, message, false, shouldExclude);
    }

    @Override
    public int broadcastMessage(final String permission, final String message) {
        return broadcastMessage(null, permission, message, false, null);
    }

    private int broadcastMessage(final IUser sender, final String permission, final String message, final boolean keywords, final Predicate<IUser> shouldExclude) {
        if (sender != null && sender.isHidden()) {
            return 0;
        }

        IText broadcast = new SimpleTextInput(message);

        final Collection<Player> players = getOnlinePlayers();
        for (final Player player : players) {
            final User user = getUser(player);
            if (permission == null && (sender == null || !user.isIgnoredPlayer(sender)) || permission != null && user.isAuthorized(permission)) {
                if (shouldExclude != null && shouldExclude.test(user)) {
                    continue;
                }
                if (keywords) {
                    broadcast = new KeywordReplacer(broadcast, new CommandSource(this, player), this, false);
                }
                for (final String messageText : broadcast.getLines()) {
                    user.sendMessage(messageText);
                }
            }
        }

        return players.size();
    }

    @Override
    public void broadcastTl(final String tlKey, final Object... args) {
        broadcastTl(null, null, false, tlKey, args);
    }

    @Override
    public void broadcastTl(final IUser sender, final String tlKey, final Object... args) {
        broadcastTl(sender, null, false, tlKey, args);
    }

    @Override
    public void broadcastTl(final IUser sender, final String permission, final String tlKey, final Object... args) {
        broadcastTl(sender, u -> !u.isAuthorized(permission), false, tlKey, args);
    }

    @Override
    public void broadcastTl(IUser sender, Predicate<IUser> shouldExclude, String tlKey, Object... args) {
        broadcastTl(sender, shouldExclude, false, tlKey, args);
    }

    @Override
    public void broadcastTl(final IUser sender, final Predicate<IUser> shouldExclude, final boolean parseKeywords, final String tlKey, final Object... args) {
        if (sender != null && sender.isHidden()) {
            return;
        }

        for (final User user : getOnlineUsers()) {
            if (sender != null && user.isIgnoredPlayer(sender)) {
                continue;
            }

            if (shouldExclude != null && shouldExclude.test(user)) {
                continue;
            }

            final Object[] processedArgs;
            if (parseKeywords) {
                processedArgs = I18n.mutateArgs(args, s -> new KeywordReplacer(new SimpleTextInput(s.toString()), new CommandSource(this, user.getBase()), this, false).getLines().get(0));
            } else {
                processedArgs = args;
            }

            user.sendTl(tlKey, processedArgs);
        }
    }

    @Override
    public BukkitTask runTaskAsynchronously(final Runnable run) {
        return this.getScheduler().runTaskAsynchronously(this, run);
    }

    @Override
    public BukkitTask runTaskLaterAsynchronously(final Runnable run, final long delay) {
        return this.getScheduler().runTaskLaterAsynchronously(this, run, delay);
    }

    @Override
    public BukkitTask runTaskTimerAsynchronously(final Runnable run, final long delay, final long period) {
        return this.getScheduler().runTaskTimerAsynchronously(this, run, delay, period);
    }

    @Override
    public int scheduleSyncDelayedTask(final Runnable run) {
        return this.getScheduler().scheduleSyncDelayedTask(this, run);
    }

    @Override
    public int scheduleSyncDelayedTask(final Runnable run, final long delay) {
        return this.getScheduler().scheduleSyncDelayedTask(this, run, delay);
    }

    @Override
    public int scheduleSyncRepeatingTask(final Runnable run, final long delay, final long period) {
        return this.getScheduler().scheduleSyncRepeatingTask(this, run, delay, period);
    }

    @Override
    public PermissionsHandler getPermissionsHandler() {
        return permissionsHandler;
    }

    @Override
    public AlternativeCommandsHandler getAlternativeCommandsHandler() {
        return alternativeCommandsHandler;
    }

    @Override
    public IItemDb getItemDb() {
        return itemDb;
    }

    @Override
    @Deprecated
    public UserMap getUserMap() {
        return legacyUserMap;
    }

    @Override
    public ModernUserMap getUsers() {
        return userMap;
    }

    @Override
    public BalanceTop getBalanceTop() {
        return balanceTop;
    }

    @Override
    public I18n getI18n() {
        return i18n;
    }

    /**
     * The per-file reload this plugin serves, so {@code /essence reload <file>} and the menus reload one file from a
     * candidate that was parsed and validated first.
     *
     * @return the reload service
     */
    public dev.essence.core.config.reload.ConfigReloadService getConfigReload() {
        return configReload;
    }

    /**
     * The draft editor the menus open a configuration file with, so an edit is written, validated and reloaded through
     * the same store that reads the file at startup.
     *
     * @return the editor
     */
    public dev.essence.core.config.edit.ConfigEditor getConfigEditor() {
        return configEditor;
    }

    @Override
    public EssenceTimer getTimer() {
        return timer;
    }

    @Override
    public MailService getMail() {
        return mail;
    }

    @Override
    public List<String> getVanishedPlayers() {
        return Collections.unmodifiableList(new ArrayList<>(vanishedPlayers));
    }

    @Override
    public Collection<String> getVanishedPlayersNew() {
        return vanishedPlayers;
    }

    @Override
    public Collection<Player> getOnlinePlayers() {
        return (Collection<Player>) getServer().getOnlinePlayers();
    }

    @Override
    public Iterable<User> getOnlineUsers() {
        final List<User> onlineUsers = new ArrayList<>();
        for (final Player player : getOnlinePlayers()) {
            onlineUsers.add(getUser(player));
        }
        return onlineUsers;
    }

    @Override
    public CustomItemResolver getCustomItemResolver() {
        return customItemResolver;
    }

    @Override
    public PluginCommand getPluginCommand(final String cmd) {
        return this.getCommand(cmd);
    }

    @Override
    public AdventureFacet getAdventureFacet() {
        return adventureFacet;
    }

    private AbstractItemDb getItemDbFromConfig() {
        final String setting = settings.getItemDbType();

        if (setting.equalsIgnoreCase("json")) {
            return new FlatItemDb(this);
        } else if (setting.equalsIgnoreCase("csv")) {
            return new LegacyItemDb(this);
        } else {
            final VersionUtil.BukkitVersion version = VersionUtil.getServerBukkitVersion();

            if (version.isHigherThanOrEqualTo(VersionUtil.v1_13_0_R01)) {
                return new FlatItemDb(this);
            } else {
                return new LegacyItemDb(this);
            }
        }
    }

    private static class EssenceWorldListener implements Listener, Runnable {
        private transient final IEssence ess;

        EssenceWorldListener(final IEssence ess) {
            this.ess = ess;
        }

        @EventHandler(priority = EventPriority.LOW)
        public void onWorldLoad(final WorldLoadEvent event) {
            PermissionsDefaults.registerBackDefaultFor(event.getWorld());
        }

        @Override
        public void run() {
            ess.reload();
        }
    }
}
