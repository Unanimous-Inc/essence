package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.Mob;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.mobstack.SpawnerEntry;
import dev.essence.core.mobstack.SpawnerRules;
import dev.essence.core.mobstack.SpawnerUpgradeMenu;
import dev.essence.core.mobstack.Spawners;
import dev.essence.core.utils.EnumUtil;
import dev.essence.core.utils.LocationUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.provider.SpawnerBlockProvider;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.block.BlockState;
import org.bukkit.block.CreatureSpawner;

import java.util.Locale;

public class Commandspawner extends EssenceCommand {

    private static final Material MOB_SPAWNER = EnumUtil.getMaterial("SPAWNER", "MOB_SPAWNER");
    private static final String SPAWNER_ADMIN_NODE = "essence.spawner.admin";
    private static final int MIN_INTERVAL_TICKS = 20;
    private static final int MAX_INTERVAL_TICKS = 72000;

    public Commandspawner() {
        super("spawner");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length >= 1) {
            final String sub = args[0].toLowerCase(Locale.ENGLISH);
            if ("set".equals(sub) || "remove".equals(sub) || "info".equals(sub)) {
                customSpawner(user, sub, args);
                return;
            }
            if ("upgrade".equals(sub)) {
                upgrade(user);
                return;
            }
        }
        if (args.length < 1 || args[0].length() < 2) {
            throw new NotEnoughArgumentsException(user.playerTl("mobsAvailable", StringUtil.joinList(Mob.getMobList())));
        }

        final Location target = LocationUtil.getTarget(user.getBase());

        if (target.getBlock().getType() != MOB_SPAWNER) {
            throw new TranslatableException("mobSpawnTarget");
        }

        final String name = args[0];
        int delay = 0;

        final Mob mob = Mob.fromName(name);
        if (mob == null) {
            throw new TranslatableException("invalidMob");
        }

        if (ess.getSettings().getProtectPreventSpawn(mob.getType().toString().toLowerCase(Locale.ENGLISH))) {
            throw new TranslatableException("disabledToSpawnMob");
        }
        if (!user.isAuthorized("essence.spawner." + mob.name.toLowerCase(Locale.ENGLISH))) {
            throw new TranslatableException("noPermToSpawnMob");
        }

        if (args.length > 1 && NumberUtil.isInt(args[1]) && user.isAuthorized("essence.spawner.delay")) {
            delay = Integer.parseInt(args[1]);
        }
        final Trade charge = new Trade("spawner-" + mob.name.toLowerCase(Locale.ENGLISH), ess);
        charge.isAffordableFor(user);
        try {
            final CreatureSpawner spawner = (CreatureSpawner) target.getBlock().getState();
            spawner.setSpawnedType(mob.getType());
            if (delay > 0) {
                final SpawnerBlockProvider spawnerBlockProvider = ess.provider(SpawnerBlockProvider.class);
                spawnerBlockProvider.setMinSpawnDelay(spawner, 1);
                spawnerBlockProvider.setMaxSpawnDelay(spawner, Integer.MAX_VALUE);
                spawnerBlockProvider.setMinSpawnDelay(spawner, delay);
                spawnerBlockProvider.setMaxSpawnDelay(spawner, delay);
            }
            spawner.setDelay(delay);
            spawner.update();
        } catch (final Throwable ex) {
            throw new TranslatableException(ex, "mobSpawnError");
        }
        charge.charge(user);
        user.sendTl("setSpawner", mob.name);

    }

    private void upgrade(final User user) throws Exception {
        final Essence ess = (Essence) this.ess;
        if (!ess.getModules().isEnabled(CoreModule.MOBSTACK)) {
            throw new TranslatableException("mobstackSpawnerOff");
        }
        if (!user.isAuthorized("essence.spawner.upgrade")) {
            throw new TranslatableException("noPerm", "essence.spawner.upgrade");
        }
        final Location target = LocationUtil.getTarget(user.getBase());
        if (target.getBlock().getType() != MOB_SPAWNER) {
            throw new TranslatableException("mobstackSpawnerTarget");
        }
        final SpawnerEntry entry = ess.getSpawners().at(target);
        if (entry == null) {
            throw new TranslatableException("mobstackSpawnerNone");
        }
        if (!new SpawnerRules(ess).upgradesEnabled()) {
            throw new TranslatableException("spawnerUpgradeOff");
        }
        final SpawnerUpgradeMenu menu = SpawnerUpgradeMenu.build(ess, user.getBase(), target);
        if (menu == null) {
            throw new TranslatableException("mobstackSpawnerNone");
        }
        user.getBase().openInventory(menu.getInventory());
    }

    private void customSpawner(final User user, final String action, final String[] args) throws Exception {
        if (!user.isAuthorized(SPAWNER_ADMIN_NODE)) {
            throw new TranslatableException("noPerm", SPAWNER_ADMIN_NODE);
        }
        final Essence ess = (Essence) this.ess;
        if (!ess.getModules().isEnabled(CoreModule.MOBSTACK)) {
            throw new TranslatableException("mobstackSpawnerOff");
        }
        final Location target = LocationUtil.getTarget(user.getBase());
        if (target.getBlock().getType() != MOB_SPAWNER) {
            throw new TranslatableException("mobstackSpawnerTarget");
        }
        final Spawners store = ess.getSpawners();
        if ("set".equals(action)) {
            setCustomSpawner(user, store, target, args);
            return;
        }
        if ("remove".equals(action)) {
            if (!store.remove(target)) {
                throw new TranslatableException("mobstackSpawnerNone");
            }
            user.sendTl("mobstackSpawnerRemoved");
            return;
        }
        final SpawnerEntry entry = store.at(target);
        if (entry == null) {
            throw new TranslatableException("mobstackSpawnerNone");
        }
        user.sendTl("mobstackSpawnerInfo", entry.getType().name().toLowerCase(Locale.ENGLISH),
                entry.getInterval(), entry.getX() + ", " + entry.getY() + ", " + entry.getZ());
    }

    private void setCustomSpawner(final User user, final Spawners store, final Location target, final String[] args)
            throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final Mob mob = Mob.fromName(args[1]);
        if (mob == null || mob.getType() == null || !mob.getType().isSpawnable() || !mob.getType().isAlive()) {
            throw new TranslatableException("mobstackSpawnerInvalidType", args[1]);
        }
        int interval = 0;
        if (args.length >= 3) {
            if (!NumberUtil.isInt(args[2])) {
                throw new TranslatableException("mobstackSpawnerInterval", args[2]);
            }
            interval = Integer.parseInt(args[2]);
            if (interval < MIN_INTERVAL_TICKS || interval > MAX_INTERVAL_TICKS) {
                throw new TranslatableException("mobstackSpawnerInterval", args[2]);
            }
        }
        final SpawnerEntry entry;
        try {
            entry = store.set(target, mob.getType(), interval, user.getUUID().toString());
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("mobstackRefused", refused.getMessage());
        }
        silenceVanilla(target);
        user.sendTl("mobstackSpawnerSet", entry.getType().name().toLowerCase(Locale.ENGLISH), entry.getInterval());
    }

    private static void silenceVanilla(final Location target) {
        final BlockState state = target.getBlock().getState();
        if (state instanceof CreatureSpawner) {
            final CreatureSpawner spawner = (CreatureSpawner) state;
            spawner.setRequiredPlayerRange(0);
            spawner.update();
        }
    }
}
