package com.camdaloon.smpbasics;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class ShopFeature implements Listener {
    private static final String PREFIX = "smpbasics:";
    private static final int QUICK_BUY_SLOTS = 4;
    private final SMPBasics plugin;
    private final File dataFile;
    private final YamlConfiguration data;
    private final Map<UUID, List<Material>> quickBuy = new HashMap<>();
    private final Map<UUID, QuickBuyOrigin> quickBuyOrigins = new HashMap<>();

    public ShopFeature(SMPBasics plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "quick-buy.yml");
        this.data = dataFile.exists() ? YamlConfiguration.loadConfiguration(dataFile) : new YamlConfiguration();
        loadQuickBuy();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        plugin.getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS, event -> {
            event.registrar().register("shop", "Open the server shop.", (source, args) -> {
                if (source.getSender() instanceof Player player) openShop(player);
                else source.getSender().sendMessage("This command can only be used by a player.");
            });
            event.registrar().register("quickbuy", "Open your Quick Buy menu.", (source, args) -> {
                if (source.getSender() instanceof Player player) openQuickBuy(player);
                else source.getSender().sendMessage("This command can only be used by a player.");
            });
        });
    }

    public void openShop(Player player) {
        if (!plugin.getConfig().getBoolean("features.shop", true)) {
            player.sendMessage(Component.text("The Shop is disabled."));
            return;
        }
        String mode = plugin.getConfig().getString("shop.mode", "both").toLowerCase(Locale.ROOT);
        List<Map<?, ?>> entries = plugin.getConfig().getMapList("shop.items");
        List<ActionButton> buttons = new ArrayList<>();
        if (mode.equals("fixed") || mode.equals("both")) for (int i = 0; i < entries.size() && buttons.size() < 6; i++) {
            Map<?, ?> entry = entries.get(i);
            Material material = material(entry.get("material"));
            if (material == null || !material.isItem()) continue;
            int amount = Math.max(1, number(entry.get("amount"), 1));
            double price = decimal(entry.get("price"), -1);
            if (!Double.isFinite(price) || price <= 0) continue;
            int index = i;
            String label = amount + "x " + pretty(material) + " - " + plugin.getMoneyFeature().format(price);
            buttons.add(button(label, "shop.buy." + index, "Buy " + amount + " for " + plugin.getMoneyFeature().format(price) + "."));
        }
        if ((mode.equals("quick-buy") || mode.equals("both")) && plugin.getConfig().getBoolean("features.quick-buy", true)) buttons.add(button("Quick Buy", "shop.quickbuy", "Buy the cheapest player listings for items you choose."));
        if (buttons.isEmpty()) buttons.add(button("No items configured", "shop.empty", "Configure shop.mode and shop.items in config.yml."));
        buttons.add(button("Back", "shop.back", "Return to Server Options."));
        show(player, "Shop", "Server-priced items and player-market quick purchases.", buttons);
    }

    public void openQuickBuy(Player player) {
        openQuickBuy(player, QuickBuyOrigin.MAIN);
    }

    public void openQuickBuyFromAuction(Player player) {
        openQuickBuy(player, QuickBuyOrigin.AUCTION);
    }

    private void openQuickBuy(Player player, QuickBuyOrigin origin) {
        quickBuyOrigins.put(player.getUniqueId(), origin);
        if (!plugin.getConfig().getBoolean("features.quick-buy", true)) {
            player.sendMessage(Component.text("Quick Buy is disabled."));
            return;
        }
        List<Material> items = quickBuy.computeIfAbsent(player.getUniqueId(), ignored -> new ArrayList<>());
        List<ActionButton> buttons = new ArrayList<>();
        for (Material material : items) {
            buttons.add(button(pretty(material), "quickbuy.buy." + material.name().toLowerCase(Locale.ROOT), "Buy the cheapest available Auction House listing."));
        }
        while (buttons.size() < QUICK_BUY_SLOTS) {
            int slot = buttons.size();
            buttons.add(button("Empty Slot " + (slot + 1), "quickbuy.empty", "Use Edit Quick Buy to add an item."));
        }
        buttons.add(button("Edit Quick Buy", "quickbuy.edit", "Add or remove items from your Quick Buy slots."));
        buttons.add(button("Back", "quickbuy.exit", "Return to the previous menu."));
        show(player, "Quick Buy", "Select an item to instantly buy its cheapest Auction House listing.", buttons);
    }

    private void openEdit(Player player) {
        List<Material> items = quickBuy.computeIfAbsent(player.getUniqueId(), ignored -> new ArrayList<>());
        List<ActionButton> buttons = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            Material material = items.get(i);
            buttons.add(button("Remove " + pretty(material), "quickbuy.remove." + i, "Remove this item from your Quick Buy slots."));
        }
        if (items.size() < QUICK_BUY_SLOTS) buttons.add(button("Add Item", "quickbuy.add", "Enter a Minecraft item name such as DIAMOND or DIAMOND_SWORD."));
        buttons.add(button("Back", "quickbuy.back", "Return to Quick Buy."));
        show(player, "Edit Quick Buy", "Choose an item to remove or add another item.", buttons);
    }

    private void openAddDialog(Player player) {
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("Add Quick Buy Item"))
                .body(List.of(DialogBody.plainMessage(Component.text("Enter a Minecraft item ID, for example DIAMOND, DIAMOND_SWORD, or ENCHANTED_GOLDEN_APPLE."))))
                .inputs(List.of(DialogInput.text("material", 250, Component.text("Item"), true, "", 64, null)))
                .build())
            .type(DialogType.multiAction(List.of(
                button("Cancel", "quickbuy.edit", "Return to Quick Buy editing."),
                button("Add", "quickbuy.add.submit", "Add this item to your Quick Buy slots.")
            ), null, 2))
        );
        player.showDialog(dialog);
    }

    private void buyShopItem(Player player, int index) {
        List<Map<?, ?>> entries = plugin.getConfig().getMapList("shop.items");
        if (index < 0 || index >= entries.size()) return;
        Map<?, ?> entry = entries.get(index);
        Material material = material(entry.get("material"));
        int amount = Math.max(1, number(entry.get("amount"), 1));
        double price = decimal(entry.get("price"), -1);
        if (material == null || !material.isItem() || !Double.isFinite(price) || price <= 0) return;
        if (!plugin.getMoneyFeature().available()) {
            player.sendMessage(Component.text("The configured money economy is unavailable or disabled."));
            return;
        }
        if (!plugin.getMoneyFeature().has(player.getUniqueId(), price)) {
            player.sendMessage(Component.text("You cannot afford that item."));
            return;
        }
        ItemStack purchase = new ItemStack(material, amount);
        if (!canFit(player, purchase)) {
            player.sendMessage(Component.text("Your inventory does not have enough room."));
            return;
        }
        if (!plugin.getMoneyFeature().withdraw(player.getUniqueId(), price)) {
            player.sendMessage(Component.text("Payment failed. Please try again."));
            return;
        }
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(purchase);
        if (!leftovers.isEmpty()) {
            plugin.getMoneyFeature().deposit(player.getUniqueId(), price);
            player.sendMessage(Component.text("Purchase failed and your money was returned."));
            return;
        }
        player.sendMessage(Component.text("Bought " + amount + "x " + pretty(material) + " for " + plugin.getMoneyFeature().format(price) + "."));
        openShop(player);
    }

    private boolean canFit(Player player, ItemStack item) {
        int remaining = item.getAmount();
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack == null || stack.getType().isAir()) remaining -= Math.min(remaining, item.getMaxStackSize());
            else if (stack.isSimilar(item)) remaining -= Math.max(0, stack.getMaxStackSize() - stack.getAmount());
            if (remaining <= 0) return true;
        }
        return remaining <= 0;
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        if (!event.getIdentifier().namespace().equals("smpbasics")) return;
        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) return;
        Player player = connection.getPlayer();
        String action = event.getIdentifier().value();
        if (action.equals("shop")) openShop(player);
        else if (action.equals("quickbuy")) openQuickBuy(player);
        else if (action.equals("shop.quickbuy")) openQuickBuy(player, QuickBuyOrigin.SHOP);
        else if (action.equals("shop.back")) plugin.openMainMenu(player);
        else if (action.startsWith("shop.buy.")) {
            try { buyShopItem(player, Integer.parseInt(action.substring("shop.buy.".length()))); }
            catch (NumberFormatException ignored) { }
        } else if (action.equals("shop.empty")) openShop(player);
        else if (action.equals("quickbuy.edit")) openEdit(player);
        else if (action.equals("quickbuy.back")) openQuickBuy(player);
        else if (action.equals("quickbuy.add")) openAddDialog(player);
        else if (action.equals("quickbuy.add.submit")) {
            String raw = event.getDialogResponseView() == null ? "" : event.getDialogResponseView().getText("material");
            addQuickBuyItem(player, raw);
        } else if (action.startsWith("quickbuy.remove.")) {
            try {
                int index = Integer.parseInt(action.substring("quickbuy.remove.".length()));
                List<Material> items = quickBuy.getOrDefault(player.getUniqueId(), new ArrayList<>());
                if (index >= 0 && index < items.size()) {
                    items.remove(index);
                    saveQuickBuy();
                }
                openEdit(player);
            } catch (NumberFormatException ignored) { }
        } else if (action.startsWith("quickbuy.buy.")) {
            String id = action.substring("quickbuy.buy.".length());
            Material material = Material.matchMaterial(id);
            if (material != null) {
                plugin.getAuctionHouse().quickBuy(player, material);
                openQuickBuy(player, quickBuyOrigins.getOrDefault(player.getUniqueId(), QuickBuyOrigin.MAIN));
            }
        }
    }

    private void addQuickBuyItem(Player player, String raw) {
        Material material = raw == null ? null : Material.matchMaterial(raw.trim().toUpperCase(Locale.ROOT));
        List<Material> items = quickBuy.computeIfAbsent(player.getUniqueId(), ignored -> new ArrayList<>());
        if (material == null || !material.isItem() || material.isAir()) {
            player.sendMessage(Component.text("That is not a valid item ID."));
            openEdit(player);
            return;
        }
        if (items.contains(material)) {
            player.sendMessage(Component.text("That item is already in your Quick Buy slots."));
            openEdit(player);
            return;
        }
        if (items.size() >= QUICK_BUY_SLOTS) {
            player.sendMessage(Component.text("Your Quick Buy slots are full."));
            openEdit(player);
            return;
        }
        items.add(material);
        saveQuickBuy();
        player.sendMessage(Component.text(pretty(material) + " was added to Quick Buy."));
        openQuickBuy(player);
    }

    private enum QuickBuyOrigin { MAIN, SHOP, AUCTION }

    private void loadQuickBuy() {
        for (String key : data.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                List<Material> items = new ArrayList<>();
                for (String name : data.getStringList(key)) {
                    Material material = Material.matchMaterial(name);
                    if (material != null && material.isItem() && !material.isAir() && items.size() < QUICK_BUY_SLOTS) items.add(material);
                }
                quickBuy.put(uuid, items);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private void saveQuickBuy() {
        for (Map.Entry<UUID, List<Material>> entry : quickBuy.entrySet()) data.set(entry.getKey().toString(), entry.getValue().stream().map(Enum::name).toList());
        try { data.save(dataFile); }
        catch (IOException exception) { plugin.getLogger().severe("Could not save Quick Buy data: " + exception.getMessage()); }
    }

    private void show(Player player, String title, String description, List<ActionButton> buttons) {
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text(title))
                .body(List.of(DialogBody.plainMessage(Component.text(description))))
                .build())
            .type(DialogType.multiAction(buttons, null, 2))
        );
        player.showDialog(dialog);
    }

    private ActionButton button(String label, String action, String tooltip) {
        return ActionButton.builder(Component.text(label))
            .tooltip(Component.text(tooltip))
            .action(DialogAction.customClick(Key.key(PREFIX + action), null))
            .build();
    }

    private Material material(Object value) {
        return value == null ? null : Material.matchMaterial(String.valueOf(value).trim().toUpperCase(Locale.ROOT));
    }

    private int number(Object value, int fallback) {
        try { return value == null ? fallback : Integer.parseInt(String.valueOf(value)); }
        catch (NumberFormatException exception) { return fallback; }
    }

    private double decimal(Object value, double fallback) {
        try { return value == null ? fallback : MoneyFeature.parseAmount(String.valueOf(value)); }
        catch (NumberFormatException exception) { return fallback; }
    }

    private String pretty(Material material) {
        String[] parts = material.name().toLowerCase(Locale.ROOT).split("_");
        List<String> words = new ArrayList<>();
        for (String part : parts) words.add(part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1));
        return String.join(" ", words);
    }
}