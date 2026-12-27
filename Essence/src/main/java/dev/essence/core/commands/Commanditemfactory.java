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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.itemfactory.ItemFactory;
import dev.essence.core.itemfactory.ItemTemplate;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Creates, edits, gives and lists named item templates from {@code items.yml}. */
public class Commanditemfactory extends EssenceCommand {

    private static final int DEFAULT_MENU_ROWS = 1;

    public Commanditemfactory() {
        super("itemfactory");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final ItemFactory factory = ((Essence) this.ess).getItemFactory();
        if (args.length == 0 || "list".equalsIgnoreCase(args[0])) {
            list(sender, factory);
            return;
        }
        final String sub = args[0].toLowerCase(Locale.ENGLISH);
        switch (sub) {
            case "menu":
                menu(sender, factory);
                return;
            case "create":
                create(sender, factory, args);
                return;
            case "edit":
                edit(sender, factory, args);
                return;
            case "name":
                name(sender, factory, args);
                return;
            case "lore":
                lore(sender, factory, args);
                return;
            case "enchant":
                enchant(sender, factory, args);
                return;
            case "glow":
                glow(sender, factory, args);
                return;
            case "unbreakable":
                unbreakable(sender, factory, args);
                return;
            case "delete":
                delete(sender, factory, args);
                return;
            case "give":
                give(server, sender, factory, args);
                return;
            default:
                throw new NotEnoughArgumentsException();
        }
    }

    private void list(final CommandSource sender, final ItemFactory factory) {
        final List<String> ids = new ArrayList<>();
        for (final ItemTemplate template : factory.all().values()) {
            if (canSee(sender, template)) {
                ids.add(template.id());
            }
        }
        if (ids.isEmpty()) {
            sender.sendTl("itemFactoryListEmpty");
            return;
        }
        sender.sendTl("itemFactoryList", String.join(", ", ids));
    }

    private void menu(final CommandSource sender, final ItemFactory factory) throws TranslatableException {
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final Player player = sender.getPlayer();
        final List<ItemTemplate> visible = new ArrayList<>();
        for (final ItemTemplate template : factory.all().values()) {
            if (player.hasPermission(template.permission())) {
                visible.add(template);
            }
        }
        final int rows = Math.min(6, Math.max(DEFAULT_MENU_ROWS, (visible.size() + 8) / 9));
        final String title = ((Settings) ((Essence) this.ess).getSettings()).getConfig()
                .getString("item-factory.menu-title", "Item Factory");
        final Inventory menu = Bukkit.createInventory(null, rows * 9, title);
        for (final ItemTemplate template : visible) {
            menu.addItem(template.item());
        }
        player.openInventory(menu);
    }

    private void create(final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        requireAdmin(sender);
        if (args.length < 2 || args.length > 3) {
            throw new NotEnoughArgumentsException();
        }
        final String id = args[1].toLowerCase(Locale.ENGLISH);
        if (factory.get(id) != null) {
            throw new TranslatableException("itemFactoryExists", id);
        }
        if (factory.all().size() >= factory.maxTemplates()) {
            throw new TranslatableException("itemFactoryMaxTemplates", String.valueOf(factory.maxTemplates()));
        }
        final ItemStack item;
        if (args.length == 3) {
            final Material material = Material.matchMaterial(args[2]);
            if (material == null || material == Material.AIR) {
                throw new TranslatableException("itemFactoryBadMaterial", args[2]);
            }
            item = new ItemStack(material, 1);
        } else {
            if (!sender.isPlayer()) {
                throw new TranslatableException("itemFactoryNoItem");
            }
            final ItemStack hand = sender.getPlayer().getInventory().getItemInMainHand();
            if (hand == null || hand.getType() == Material.AIR) {
                throw new TranslatableException("itemFactoryNoItem");
            }
            item = hand.clone();
        }
        write(() -> factory.create(id, item), id);
        sender.sendTl("itemFactoryCreated", id);
    }

    private void edit(final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        requireAdmin(sender);
        if (args.length != 2) {
            throw new NotEnoughArgumentsException();
        }
        final String id = args[1].toLowerCase(Locale.ENGLISH);
        require(factory, id);
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final ItemStack hand = sender.getPlayer().getInventory().getItemInMainHand();
        if (hand == null || hand.getType() == Material.AIR) {
            throw new TranslatableException("itemFactoryNoItem");
        }
        write(() -> factory.replace(id, hand.clone()), id);
        sender.sendTl("itemFactoryUpdated", id);
    }

    private void name(final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        requireAdmin(sender);
        if (args.length < 3) {
            throw new NotEnoughArgumentsException();
        }
        final String id = args[1].toLowerCase(Locale.ENGLISH);
        final ItemTemplate template = require(factory, id);
        final ItemStack item = template.item();
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            throw new TranslatableException("itemFactoryUnknown", id);
        }
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', join(args, 2)));
        item.setItemMeta(meta);
        write(() -> factory.replace(id, item), id);
        sender.sendTl("itemFactoryUpdated", id);
    }

    private void lore(final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        requireAdmin(sender);
        if (args.length < 3) {
            throw new NotEnoughArgumentsException();
        }
        final String id = args[1].toLowerCase(Locale.ENGLISH);
        final ItemTemplate template = require(factory, id);
        final ItemStack item = template.item();
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            throw new TranslatableException("itemFactoryUnknown", id);
        }
        final List<String> lines = meta.hasLore() && meta.getLore() != null ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        lines.add(ChatColor.translateAlternateColorCodes('&', join(args, 2)));
        meta.setLore(lines);
        item.setItemMeta(meta);
        write(() -> factory.replace(id, item), id);
        sender.sendTl("itemFactoryUpdated", id);
    }

    private void enchant(final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        requireAdmin(sender);
        if (args.length < 3 || args.length > 4) {
            throw new NotEnoughArgumentsException();
        }
        final String id = args[1].toLowerCase(Locale.ENGLISH);
        final ItemTemplate template = require(factory, id);
        final Enchantment enchantment = Enchantment.getByName(args[2].toUpperCase(Locale.ENGLISH));
        if (enchantment == null) {
            throw new TranslatableException("itemFactoryUnknownEnchant", args[2]);
        }
        int level = 1;
        if (args.length == 4) {
            try {
                level = Integer.parseInt(args[3]);
            } catch (final NumberFormatException refused) {
                throw new TranslatableException("itemFactoryInvalidLevel", "10");
            }
            if (level < 1 || level > 10) {
                throw new TranslatableException("itemFactoryInvalidLevel", "10");
            }
        }
        final ItemStack item = template.item();
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            throw new TranslatableException("itemFactoryUnknown", id);
        }
        meta.addEnchant(enchantment, level, true);
        item.setItemMeta(meta);
        write(() -> factory.replace(id, item), id);
        sender.sendTl("itemFactoryUpdated", id);
    }

    private void glow(final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        requireAdmin(sender);
        if (args.length != 3) {
            throw new NotEnoughArgumentsException();
        }
        final String id = args[1].toLowerCase(Locale.ENGLISH);
        final ItemTemplate template = require(factory, id);
        final ItemStack item = template.item();
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            throw new TranslatableException("itemFactoryUnknown", id);
        }
        setGlow(meta, parseFlag(args[2]));
        item.setItemMeta(meta);
        write(() -> factory.replace(id, item), id);
        sender.sendTl("itemFactoryUpdated", id);
    }

    private void unbreakable(final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        requireAdmin(sender);
        if (args.length != 3) {
            throw new NotEnoughArgumentsException();
        }
        final String id = args[1].toLowerCase(Locale.ENGLISH);
        final ItemTemplate template = require(factory, id);
        final ItemStack item = template.item();
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            throw new TranslatableException("itemFactoryUnknown", id);
        }
        meta.setUnbreakable(parseFlag(args[2]));
        item.setItemMeta(meta);
        write(() -> factory.replace(id, item), id);
        sender.sendTl("itemFactoryUpdated", id);
    }

    private void delete(final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        requireAdmin(sender);
        if (args.length != 2) {
            throw new NotEnoughArgumentsException();
        }
        final String id = args[1].toLowerCase(Locale.ENGLISH);
        require(factory, id);
        write(() -> factory.delete(id), id);
        sender.sendTl("itemFactoryDeleted", id);
    }

    private void give(final Server server, final CommandSource sender, final ItemFactory factory, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.itemfactory.give")) {
            throw new TranslatableException("noPerm", "essence.itemfactory.give");
        }
        if (args.length != 3) {
            throw new NotEnoughArgumentsException();
        }
        final User target = getPlayer(server, sender, args, 1);
        final String id = args[2].toLowerCase(Locale.ENGLISH);
        final ItemTemplate template = require(factory, id);
        final Map<Integer, ItemStack> leftover = target.getBase().getInventory().addItem(template.item());
        for (final ItemStack rest : leftover.values()) {
            target.getBase().getWorld().dropItemNaturally(target.getBase().getLocation(), rest);
        }
        sender.sendTl("itemFactoryGiven", target.getName(), id);
        target.sendTl("itemFactoryReceived", id);
    }

    private static ItemTemplate require(final ItemFactory factory, final String id) throws TranslatableException {
        final ItemTemplate template = factory.get(id);
        if (template == null) {
            throw new TranslatableException("itemFactoryUnknown", id);
        }
        return template;
    }

    private static void requireAdmin(final CommandSource sender) throws TranslatableException {
        if (!sender.isAuthorized("essence.itemfactory.admin")) {
            throw new TranslatableException("noPerm", "essence.itemfactory.admin");
        }
    }

    private static boolean canSee(final CommandSource sender, final ItemTemplate template) {
        return !sender.isPlayer() || sender.getPlayer().hasPermission(template.permission());
    }

    private static boolean parseFlag(final String text) throws TranslatableException {
        if ("true".equalsIgnoreCase(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text)) {
            return false;
        }
        throw new TranslatableException("itemFactoryInvalidFlag");
    }

    private static String join(final String[] args, final int from) {
        final StringBuilder text = new StringBuilder();
        for (int i = from; i < args.length; i++) {
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(args[i]);
        }
        return text.toString();
    }

    private static void setGlow(final ItemMeta meta, final boolean glow) {
        try {
            final Method setter = ItemMeta.class.getMethod("setEnchantmentGlintOverride", Boolean.class);
            setter.invoke(meta, Boolean.valueOf(glow));
            return;
        } catch (final ReflectiveOperationException ignored) {
            // Older server API: fall back to a hidden enchantment for the glint.
        }
        final Enchantment luck = Enchantment.getByName("LUCK");
        if (glow) {
            if (luck != null) {
                meta.addEnchant(luck, 1, true);
            }
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        } else {
            if (luck != null) {
                meta.removeEnchant(luck);
            }
            meta.removeItemFlags(ItemFlag.HIDE_ENCHANTS);
        }
    }

    private interface StoreWrite {
        void run();
    }

    private static void write(final StoreWrite write, final String id) throws TranslatableException {
        try {
            write.run();
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("itemFactoryWriteRefused", id);
        }
    }
}
