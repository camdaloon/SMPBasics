package com.camdaloon.smpbasics;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class ShopFeature implements Listener {
    private static final int QUICK_BUY_SIZE = 54;
    private static final int QUICK_BUY_ITEM_SLOTS = 45;
    private final SMPBasics plugin;
    private final File dataFile;
    private final YamlConfiguration data;
    private final Map<UUID, List<ItemStack>> quickBuy = new HashMap<>();

    public ShopFeature(SMPBasics plugin) {
        this.plugin = plugin;
        dataFile = new File(plugin.getDataFolder(), "quick-buy.yml");
        data = dataFile.exists() ? YamlConfiguration.loadConfiguration(dataFile) : new YamlConfiguration();
        loadQuickBuy();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        plugin.getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS, event ->
            event.registrar().register("shop", "Open the configured shop or Quick Buy.", (source, args) -> {
                if (source.getSender() instanceof Player player) openShop(player);
                else source.getSender().sendMessage("This command can only be used by a player.");
            })
        );
    }

    public void openShop(Player player) {
        if (quickBuyEnabled()) {
            openQuickBuy(player, false);
            return;
        }
        if (!plugin.getConfig().getBoolean("features.shop", true)) {
            player.sendMessage(Component.text("The Shop is disabled."));
            return;
        }
        Inventory inventory = Bukkit.createInventory(new ShopHolder(ShopPage.CATEGORIES, null, 1), 27, Component.text("Shop"));
        inventory.setItem(10, named(Material.IRON_CHESTPLATE, "§6Gear", "§7Armor, tools and useful equipment"));
        inventory.setItem(12, named(Material.COOKED_BEEF, "§6Food", "§7Food and golden apples"));
        inventory.setItem(14, named(Material.END_STONE, "§6End Blocks", "§7Items from the End"));
        inventory.setItem(16, named(Material.NETHERRACK, "§6Nether Blocks", "§7Items from the Nether"));
        inventory.setItem(22, named(Material.ARROW, "§cBack", "§7Return to Server Options"));
        player.openInventory(inventory);
    }

    public void openQuickBuyFromAuction(Player player) {
        if (quickBuyEnabled()) openQuickBuy(player, false);
        else openShop(player);
    }

    private void openQuickBuy(Player player, boolean edit) {
        if (!quickBuyEnabled()) {
            openShop(player);
            return;
        }
        Inventory inventory = Bukkit.createInventory(new QuickBuyHolder(edit), QUICK_BUY_SIZE, Component.text("Quick Buy"));
        List<ItemStack> items = quickBuy.computeIfAbsent(player.getUniqueId(), ignored -> new ArrayList<>());
        for (int i = 0; i < items.size() && i < QUICK_BUY_ITEM_SLOTS; i++) {
            ItemStack stack = items.get(i).clone();
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                meta.lore(List.of(Component.text(edit ? "§cClick to remove" : "§7Click to buy the cheapest listing")));
                stack.setItemMeta(meta);
            }
            inventory.setItem(i, stack);
        }
        inventory.setItem(53, named(Material.STICK, edit ? "§eFinish Editing" : "§eEdit", edit ? "§7Click to finish editing Quick Buy" : "§7Click to add or remove Quick Buy items"));
        player.openInventory(inventory);
    }

    private void openCategory(Player player, String category) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("shop.categories." + category);
        if (section == null) {
            player.sendMessage(Component.text("This shop category is not configured."));
            return;
        }
        Inventory inventory = Bukkit.createInventory(new ShopHolder(ShopPage.CATEGORY_ITEMS, category, 1), 54, Component.text(pretty(category)));
        ConfigurationSection items = section.getConfigurationSection("items");
        if (items != null) {
            int slot = 10;
            for (String key : items.getKeys(false)) {
                Material material = Material.matchMaterial(key);
                if (material == null || !material.isItem()) continue;
                ItemStack stack = configuredItem(category, key, 1);
                if (stack == null) continue;
                inventory.setItem(slot, stack);
                slot++;
                if (slot == 17) slot = 19;
                if (slot == 26) slot = 28;
                if (slot >= 35) break;
            }
        }
        inventory.setItem(49, named(Material.ARROW, "§cBack", "§7Return to the Shop categories"));
        player.openInventory(inventory);
    }

    private void openAmountMenu(Player player, String category, String itemKey, int amount) {
        ItemStack display = configuredItem(category, itemKey, amount);
        if (display == null) return;
        Inventory inventory = Bukkit.createInventory(new ShopHolder(ShopPage.AMOUNT, category, amount, itemKey), 27, Component.text("Purchase Amount"));
        inventory.setItem(4, display);
        inventory.setItem(10, named(Material.RED_STAINED_GLASS_PANE, "§c-10", "§7Subtract 10"));
        inventory.setItem(11, named(Material.RED_STAINED_GLASS_PANE, "§c-1", "§7Subtract 1"));
        inventory.setItem(13, named(Material.CHEST, "§eSet to " + (itemKey.equalsIgnoreCase("ENDER_PEARL") ? 16 : 64), "§7Set the amount to a full stack"));
        inventory.setItem(15, named(Material.LIME_STAINED_GLASS_PANE, "§a+1", "§7Add 1"));
        inventory.setItem(16, named(Material.LIME_STAINED_GLASS_PANE, "§a+10", "§7Add 10"));
        inventory.setItem(18, named(Material.ARROW, "§cBack", "§7Return to the category"));
        double price = plugin.getConfig().getDouble("shop.categories." + category + ".items." + itemKey + ".price", 100.0) * amount;
        inventory.setItem(22, named(Material.EMERALD, "§aBuy for " + plugin.getMoneyFeature().format(price), "§7Purchase " + amount + " item(s)"));
        player.openInventory(inventory);
    }

    private ItemStack configuredItem(String category, String itemKey, int amount) {
        Material material = Material.matchMaterial(itemKey);
        if (material == null || !material.isItem()) return null;
        ItemStack item = new ItemStack(material, Math.max(1, Math.min(amount, material.getMaxStackSize())));
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("shop.categories." + category + ".items." + itemKey);
        if (section != null) {
            ConfigurationSection enchants = section.getConfigurationSection("enchantments");
            if (enchants != null) {
                ItemMeta meta = item.getItemMeta();
                for (String name : enchants.getKeys(false)) {
                    Enchantment enchantment = Enchantment.getByKey(NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)));
                    if (enchantment == null) enchantment = Enchantment.getByName(name.toUpperCase(Locale.ROOT));
                    if (enchantment != null) meta.addEnchant(enchantment, Math.max(1, enchants.getInt(name, 1)), true);
                }
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
                item.setItemMeta(meta);
            }
        }
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            double unitPrice = plugin.getConfig().getDouble("shop.categories." + category + ".items." + itemKey + ".price", 100.0);
            meta.lore(List.of(Component.text("§7Price: §a" + plugin.getMoneyFeature().format(unitPrice * item.getAmount()))));
            item.setItemMeta(meta);
        }
        return item;
    }

    private void buyConfiguredItem(Player player, String category, String itemKey, int amount) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("shop.categories." + category + ".items." + itemKey);
        if (section == null) return;
        Material material = Material.matchMaterial(itemKey);
        if (material == null || !material.isItem()) return;
        int max = material.getMaxStackSize();
        amount = Math.max(1, Math.min(amount, max));
        double price = section.getDouble("price", 100.0) * amount;
        if (!plugin.getMoneyFeature().available() || !plugin.getMoneyFeature().has(player.getUniqueId(), price)) {
            player.sendMessage(Component.text("You cannot afford this purchase."));
            return;
        }
        ItemStack purchase = configuredItem(category, itemKey, amount);
        if (purchase == null || !canFit(player, purchase)) {
            player.sendMessage(Component.text("Your inventory does not have enough room."));
            return;
        }
        if (!plugin.getMoneyFeature().withdraw(player.getUniqueId(), price)) {
            player.sendMessage(Component.text("Payment failed."));
            return;
        }
        if (!player.getInventory().addItem(purchase).isEmpty()) {
            plugin.getMoneyFeature().deposit(player.getUniqueId(), price);
            player.sendMessage(Component.text("Purchase failed and your money was returned."));
            return;
        }
        player.sendMessage(Component.text("Purchased " + amount + "x " + pretty(itemKey) + " for " + plugin.getMoneyFeature().format(price) + "."));
        openCategory(player, category);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (!(holder instanceof QuickBuyHolder) && !(holder instanceof ShopHolder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        if (holder instanceof QuickBuyHolder quickHolder) {
            List<ItemStack> items = quickBuy.computeIfAbsent(player.getUniqueId(), ignored -> new ArrayList<>());
            int slot = event.getRawSlot();
            if (slot < 0) return;
            if (slot == 53 && event.getClickedInventory() == top) {
                openQuickBuy(player, !quickHolder.edit);
                return;
            }
            if (quickHolder.edit) {
                if (event.getClickedInventory() == event.getView().getBottomInventory()) {
                    ItemStack selected = event.getCurrentItem();
                    if (selected == null || selected.getType().isAir()) return;
                    if (items.size() >= QUICK_BUY_ITEM_SLOTS) {
                        player.sendMessage(Component.text("Quick Buy is full."));
                        return;
                    }
                    items.add(selected.clone());
                    saveQuickBuy();
                    openQuickBuy(player, true);
                    return;
                }
                if (event.getClickedInventory() == top && slot >= 0 && slot < QUICK_BUY_ITEM_SLOTS && slot < items.size()) {
                    items.remove(slot);
                    saveQuickBuy();
                    openQuickBuy(player, true);
                }
            } else if (event.getClickedInventory() == top && slot >= 0 && slot < QUICK_BUY_ITEM_SLOTS && slot < items.size()) {
                ItemStack selected = items.get(slot);
                plugin.getAuctionHouse().quickBuy(player, selected.getType());
                openQuickBuy(player, false);
            }
            return;
        }

        ShopHolder shop = (ShopHolder) holder;
        int slot = event.getRawSlot();
        if (event.getClickedInventory() != top) return;
        if (shop.page == ShopPage.CATEGORIES) {
            if (slot == 22) plugin.openMainMenu(player);
            else if (slot == 10) openCategory(player, "gear");
            else if (slot == 12) openCategory(player, "food");
            else if (slot == 14) openCategory(player, "end-blocks");
            else if (slot == 16) openCategory(player, "nether-blocks");
        } else if (shop.page == ShopPage.CATEGORY_ITEMS) {
            if (slot == 49) openShop(player);
            else {
                ItemStack clicked = event.getCurrentItem();
                if (clicked == null || clicked.getType().isAir()) return;
                openAmountMenu(player, shop.category, clicked.getType().name(), 1);
            }
        } else if (shop.page == ShopPage.AMOUNT) {
            int amount = shop.amount;
            int max = shop.itemKey.equalsIgnoreCase("ENDER_PEARL") ? 16 : Material.valueOf(shop.itemKey).getMaxStackSize();
            if (slot == 18) openCategory(player, shop.category);
            else if (slot == 10) openAmountMenu(player, shop.category, shop.itemKey, Math.max(1, amount - 10));
            else if (slot == 11) openAmountMenu(player, shop.category, shop.itemKey, Math.max(1, amount - 1));
            else if (slot == 13) openAmountMenu(player, shop.category, shop.itemKey, max);
            else if (slot == 15) openAmountMenu(player, shop.category, shop.itemKey, Math.min(max, amount + 1));
            else if (slot == 16) openAmountMenu(player, shop.category, shop.itemKey, Math.min(max, amount + 10));
            else if (slot == 22) buyConfiguredItem(player, shop.category, shop.itemKey, amount);
        }
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (!event.getIdentifier().namespace().equals("smpbasics")) return;
        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) return;
        String action = event.getIdentifier().value();
        if (action.equals("shop") || action.equals("quickbuy")) openShop(connection.getPlayer());
    }

    private void loadQuickBuy() {
        for (String key : data.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                List<ItemStack> items = new ArrayList<>();
                for (Object value : data.getList(key, List.of())) {
                    ItemStack item = value instanceof ItemStack stack ? stack.clone() : value instanceof String name && Material.matchMaterial(name) != null ? new ItemStack(Material.matchMaterial(name)) : null;
                    if (item != null && !item.getType().isAir() && items.size() < QUICK_BUY_ITEM_SLOTS) items.add(item);
                }
                quickBuy.put(uuid, items);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private void saveQuickBuy() {
        for (Map.Entry<UUID, List<ItemStack>> entry : quickBuy.entrySet()) data.set(entry.getKey().toString(), entry.getValue());
        try { data.save(dataFile); }
        catch (IOException exception) { plugin.getLogger().severe("Could not save Quick Buy data: " + exception.getMessage()); }
    }

    private ItemStack named(Material material, String name, String lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name));
        meta.lore(List.of(Component.text(lore)));
        item.setItemMeta(meta);
        return item;
    }

    private boolean canFit(Player player, ItemStack item) {
        int remaining = item.getAmount();
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack == null || stack.getType().isAir()) remaining -= item.getMaxStackSize();
            else if (stack.isSimilar(item)) remaining -= Math.max(0, stack.getMaxStackSize() - stack.getAmount());
            if (remaining <= 0) return true;
        }
        return false;
    }

    private boolean quickBuyEnabled() {
        return plugin.getConfig().getBoolean("shop.quick-buy.enabled", true)
            && plugin.getConfig().getBoolean("features.quick-buy", true);
    }

    private String pretty(String value) {
        String[] parts = value.toLowerCase(Locale.ROOT).replace('-', '_').split("_");
        List<String> words = new ArrayList<>();
        for (String part : parts) words.add(part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1));
        return String.join(" ", words);
    }

    private enum ShopPage { CATEGORIES, CATEGORY_ITEMS, AMOUNT }

    private static final class QuickBuyHolder implements InventoryHolder {
        private final boolean edit;
        private QuickBuyHolder(boolean edit) { this.edit = edit; }
        @Override public Inventory getInventory() { return null; }
    }

    private static final class ShopHolder implements InventoryHolder {
        private final ShopPage page;
        private final String category;
        private final int amount;
        private final String itemKey;
        private ShopHolder(ShopPage page, String category, int amount) { this(page, category, amount, null); }
        private ShopHolder(ShopPage page, String category, int amount, String itemKey) {
            this.page = page; this.category = category; this.amount = amount; this.itemKey = itemKey;
        }
        @Override public Inventory getInventory() { return null; }
    }
}
