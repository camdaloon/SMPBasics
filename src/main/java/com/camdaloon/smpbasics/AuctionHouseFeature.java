package com.camdaloon.smpbasics;

import net.kyori.adventure.text.Component;
import io.papermc.paper.connection.PlayerGameConnection;
import net.kyori.adventure.key.Key;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;

public final class AuctionHouseFeature implements Listener {
    private static final int PAGE_SIZE = 45;
    private final SMPBasics plugin;
    private final Map<Long, Listing> listings = new LinkedHashMap<>();
    private final Map<UUID, String> pendingSearch = new HashMap<>();
    private final Map<UUID, ItemStack> pendingPriceItem = new HashMap<>();
    private final File dataFile;
    private SortMode sortMode = SortMode.LOWEST;
    private long nextId = 1;

    public AuctionHouseFeature(SMPBasics plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "auction-house.yml");
        load();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public void registerCommands() {
        plugin.getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS, event -> {
            event.registrar().register("ah", "Open the Auction House, search listings, or list the item in your hand.", (source, args) -> {
                if (!(source.getSender() instanceof Player player)) {
                    source.getSender().sendMessage("This command can only be used by a player.");
                    return;
                }
                execute(player, args);
            });
            event.registrar().register("auctionhouse", "Open the Auction House.", (source, args) -> {
                if (!(source.getSender() instanceof Player player)) {
                    source.getSender().sendMessage("This command can only be used by a player.");
                    return;
                }
                execute(player, args);
            });
        });
    }

    private void execute(Player player, String[] args) {
        if (!plugin.getConfig().getBoolean("features.auction-house", true)) {
            player.sendMessage(Component.text("The Auction House is disabled."));
            return;
        }
        if (args.length == 0) {
            open(player, 0, "", false);
            return;
        }
        if (args[0].equalsIgnoreCase("sell")) {
            if (args.length != 2) {
                player.sendMessage(Component.text("Usage: /ah sell <amount>"));
                return;
            }
            double price;
            try {
                price = MoneyFeature.parseAmount(args[1]);
            } catch (NumberFormatException ex) {
                player.sendMessage(Component.text("Enter a valid price."));
                return;
            }
            createListing(player, price);
            return;
        }
        open(player, 0, String.join(" ", args), false);
    }

    private void createListing(Player player, double price) {
        if (!plugin.getMoneyFeature().available()) {
            player.sendMessage(Component.text("The configured money economy is unavailable or disabled."));
            return;
        }
        int maxSlots = Math.max(1, plugin.getConfig().getInt("auction-house.max-listing-slots", 27));
        if (listings.values().stream().filter(l -> l.seller.equals(player.getUniqueId())).count() >= maxSlots) {
            player.sendMessage(Component.text("You can have at most " + maxSlots + " active listings."));
            return;
        }
        if (!Double.isFinite(price) || price <= 0) {
            player.sendMessage(Component.text("Price must be greater than zero."));
            return;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            player.sendMessage(Component.text("Hold the item you want to list."));
            return;
        }
        ItemStack listed = hand.clone();
        player.getInventory().setItemInMainHand(null);
        Listing listing = new Listing(nextId++, player.getUniqueId(), player.getName(), price, listed, System.currentTimeMillis());
        listings.put(listing.id, listing);
        save();
        player.sendMessage(Component.text("Listed " + listed.getAmount() + "x " + displayName(listed) + " for " + plugin.getMoneyFeature().format(price) + "."));
    }

    public void open(Player player, int page, String query, boolean ownOnly) {
        String title = ownOnly ? "Auction > Your Items" : "Auction (Page " + (page + 1) + ")";
        AuctionHolder holder = new AuctionHolder(page, query, ownOnly);
        Inventory inventory = Bukkit.createInventory(holder, 54, Component.text(title));
        holder.inventory = inventory;
        List<Listing> visible = filtered(query, ownOnly, player.getUniqueId());
        int pages = Math.max(1, (visible.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int safePage = Math.max(0, Math.min(page, pages - 1));
        holder.page = safePage;
        if (ownOnly) {
            for (int i = 0; i < 27; i++) {
                if (i < visible.size()) {
                    Listing listing = visible.get(i);
                    ItemStack display = listing.item.clone();
                    ItemMeta meta = display.getItemMeta();
                    List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
                    lore.add(Component.empty());
                    lore.add(Component.text(formatPrice(listing.price), net.kyori.adventure.text.format.NamedTextColor.GREEN));
                    lore.add(Component.text("Click to cancel and return"));
                    meta.lore(lore);
                    display.setItemMeta(meta);
                    inventory.setItem(i, display);
                    holder.slotListing.put(i, listing.id);
                } else inventory.setItem(i, button(Material.GRAY_STAINED_GLASS_PANE, "Click to sell an item", "Click to choose an item to list"));
            }
            int maxSlots = Math.max(1, plugin.getConfig().getInt("auction-house.max-listing-slots", 27));
            for (int i = 27; i < 45; i++) inventory.setItem(i, button(Material.RED_STAINED_GLASS_PANE, "Unavailable", "Your configured listing limit is " + maxSlots));
        } else {
            for (int i = 0; i < PAGE_SIZE; i++) {
                int index = safePage * PAGE_SIZE + i;
                if (index >= visible.size()) break;
                Listing listing = visible.get(index);
                ItemStack display = listing.item.clone();
                ItemMeta meta = display.getItemMeta();
                List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
                lore.add(Component.text(formatPrice(listing.price), net.kyori.adventure.text.format.NamedTextColor.GREEN));
                lore.add(Component.text("Seller: " + listing.sellerName));
                lore.add(Component.text("Click to purchase"));
                meta.lore(lore);
                display.setItemMeta(meta);
                inventory.setItem(i, display);
                holder.slotListing.put(i, listing.id);
            }
        }
        inventory.setItem(47, filterButton());
        inventory.setItem(48, button(Material.ENDER_CHEST, "Quick Buy", "Click to view"));
        inventory.setItem(49, button(Material.ANVIL, "Auction", "Buy and sell items"));
        inventory.setItem(50, button(Material.SPYGLASS, "Search", "Click to search"));
        inventory.setItem(51, button(Material.CHEST, "Your Items", "Click to view your items"));
        if (ownOnly) inventory.setItem(52, button(Material.WRITABLE_BOOK, "Transactions", "Click to view your transactions"));
        if (safePage > 0) inventory.setItem(45, button(Material.ARROW, "Previous Page", "Click to view previous page"));
        if (safePage + 1 < pages) inventory.setItem(53, button(Material.ARROW, "Next Page", "Click to view next page"));
        player.openInventory(inventory);
    }

    private List<Listing> filtered(String query, boolean ownOnly, UUID owner) {
        String normalized = normalize(query);
        return listings.values().stream()
            .filter(l -> !ownOnly || l.seller.equals(owner))
            .filter(l -> matches(l.item, normalized))
            .sorted(switch (sortMode) {
                case LOWEST -> Comparator.comparingDouble(l -> l.price);
                case HIGHEST -> Comparator.comparingDouble((Listing l) -> l.price).reversed();
                case RECENT -> Comparator.comparingLong((Listing l) -> l.created).reversed();
            })
            .collect(Collectors.toList());
    }

    private boolean matches(ItemStack item, String query) {
        if (query.isBlank()) return true;
        String name = item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        String[] tokens = query.split(" ");
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            EnchantmentMatch enchantment = enchantment(token);
            if (enchantment != null) {
                int level = enchantment.level;
                if (i + 1 < tokens.length && tokens[i + 1].matches("[ivx]+|\\d+")) {
                    level = parseLevel(tokens[++i]);
                }
                int targetLevel = level;
                boolean found = item.getEnchantments().entrySet().stream().anyMatch(e ->
                    e.getKey().getKey().getKey().contains(enchantment.key) && e.getValue() == targetLevel);
                if (!found) return false;
                continue;
            }
            if (token.matches("[ivx]+|\\d+")) continue;
            String expanded = expand(token);
            if (!name.contains(expanded) && !name.replace(" ", "").contains(expanded.replace(" ", ""))) return false;
        }
        return true;
    }

    private String normalize(String input) {
        return input.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").trim().replaceAll("\\s+", " ");
    }

    private String expand(String token) {
        return switch (token) {
            case "dia" -> "diamond";
            case "d" -> "diamond";
            case "pick", "pic" -> "pickaxe";
            case "sword", "s" -> token.equals("s") ? "sword" : token;
            case "chest", "chestplate" -> "chestplate";
            case "helm", "helmet" -> "helmet";
            case "legs" -> "leggings";
            case "boots" -> "boots";
            case "eff", "e" -> "efficiency";
            default -> token;
        };
    }

    private EnchantmentMatch enchantment(String token) {
        String key = switch (token) {
            case "eff", "e", "efficiency" -> "efficiency";
            case "sharp", "sh", "sharpness" -> "sharpness";
            case "prot", "p", "protection" -> "protection";
            case "unb", "u", "unbreaking" -> "unbreaking";
            case "fortune", "fort" -> "fortune";
            case "silk", "silk_touch" -> "silk_touch";
            case "mending", "mend" -> "mending";
            case "looting", "loot" -> "looting";
            case "power", "pow" -> "power";
            case "feather", "feather_falling", "ff" -> "feather_falling";
            default -> null;
        };
        return key == null ? null : new EnchantmentMatch(key, 1);
    }

    private int parseLevel(String value) {
        if (value.matches("\\d+")) return Integer.parseInt(value);
        return switch (value) {
            case "i" -> 1;
            case "ii" -> 2;
            case "iii" -> 3;
            case "iv" -> 4;
            case "v" -> 5;
            case "vi" -> 6;
            case "vii" -> 7;
            case "viii" -> 8;
            case "ix" -> 9;
            case "x" -> 10;
            default -> 1;
        };
    }

    private String formatPrice(double price) {
        return plugin.getMoneyFeature().format(price);
    }

    private ItemStack filterButton() {
        ItemStack item = new ItemStack(Material.HOPPER);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Filter"));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Click to change"));
        lore.add(Component.empty());
        for (SortMode mode : SortMode.values()) {
            lore.add(Component.text((mode == sortMode ? "▪ " : "  ") + mode.label,
                mode == sortMode ? net.kyori.adventure.text.format.NamedTextColor.WHITE : net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY));
        }
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack button(Material material, String name, String description) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name));
        meta.lore(List.of(Component.text(description)));
        item.setItemMeta(meta);
        return item;
    }

    private String displayName(ItemStack item) {
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(item.getItemMeta().displayName());
        return item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof AuctionHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        if (holder.ownOnly && slot >= 0 && slot < 27 && !holder.slotListing.containsKey(slot)) {
            openInsertItem(player);
            return;
        }
        if (holder.ownOnly && slot >= 27 && slot < 45) return;
        if (holder.slotListing.containsKey(slot)) {
            Listing listing = listings.get(holder.slotListing.get(slot));
            if (listing == null) return;
            if (listing.seller.equals(player.getUniqueId())) {
                if (!player.getInventory().addItem(listing.item.clone()).isEmpty()) {
                    player.sendMessage(Component.text("Your inventory is full."));
                    return;
                }
                listings.remove(listing.id);
                save();
                player.sendMessage(Component.text("Listing cancelled. Your item was returned."));
                open(player, holder.page, holder.query, true);
            } else {
                purchase(player, listing, holder);
            }
            return;
        }
        switch (slot) {
            case 47 -> {
                sortMode = SortMode.values()[(sortMode.ordinal() + 1) % SortMode.values().length];
                open(player, 0, holder.query, holder.ownOnly);
            }
            case 48 -> player.sendMessage(Component.text("Quick Buy is coming in the next Auction House stage."));
            case 49 -> open(player, 0, holder.query, false);
            case 50 -> openSearchDialog(player, holder.ownOnly);
            case 51 -> open(player, 0, "", true);
            case 52 -> {
                if (holder.ownOnly) player.sendMessage(Component.text("Transaction history will be added in the next stage."));
            }
            case 45 -> open(player, holder.page - 1, holder.query, holder.ownOnly);
            case 53 -> open(player, holder.page + 1, holder.query, holder.ownOnly);
        }
    }


    public void quickBuy(Player buyer, Material material) {
        Listing cheapest = listings.values().stream()
            .filter(listing -> listing.item.getType() == material && !listing.seller.equals(buyer.getUniqueId()))
            .min(Comparator.comparingDouble(listing -> listing.price))
            .orElse(null);
        if (cheapest == null) {
            buyer.sendMessage(Component.text("There are no available Auction House listings for " + material.name().toLowerCase(Locale.ROOT).replace('_', ' ') + "."));
            return;
        }
        purchase(buyer, cheapest, null);
    }

    private void purchase(Player buyer, Listing listing, AuctionHolder holder) {
        if (listing.seller.equals(buyer.getUniqueId())) {
            buyer.sendMessage(Component.text("You cannot purchase your own listing."));
            return;
        }
        if (!plugin.getMoneyFeature().available()) {
            buyer.sendMessage(Component.text("The configured money economy is unavailable or disabled."));
            return;
        }
        if (!plugin.getMoneyFeature().has(buyer.getUniqueId(), listing.price)) {
            buyer.sendMessage(Component.text("You cannot afford this listing."));
            return;
        }
        if (buyer.getInventory().firstEmpty() == -1) {
            buyer.sendMessage(Component.text("Your inventory is full."));
            return;
        }
        if (!plugin.getMoneyFeature().withdraw(buyer.getUniqueId(), listing.price)) {
            buyer.sendMessage(Component.text("Payment failed. Please try again."));
            return;
        }
        if (listings.remove(listing.id) == null) {
            plugin.getMoneyFeature().deposit(buyer.getUniqueId(), listing.price);
            return;
        }
        buyer.getInventory().addItem(listing.item.clone());
        double taxRate = plugin.getConfig().getBoolean("auction-house.tax.enabled", false) ? plugin.getConfig().getDouble("auction-house.tax.percentage", 0.0) / 100.0 : 0.0;
        double sellerPayment = listing.price * (1.0 - taxRate);
        plugin.getMoneyFeature().deposit(listing.seller, sellerPayment);
        save();
        buyer.sendMessage(Component.text("Purchased " + displayName(listing.item) + " for " + plugin.getMoneyFeature().format(listing.price) + "."));
        if (holder != null) open(buyer, holder.page, holder.query, holder.ownOnly);
    }

    private final Map<UUID, Boolean> searchMode = new HashMap<>();
    private final Map<UUID, PendingListing> pendingConfirmation = new HashMap<>();

    private void openSearchDialog(Player player, boolean ownOnly) {
        searchMode.put(player.getUniqueId(), ownOnly);
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("Search Auction"))
                .body(List.of(DialogBody.item(new ItemStack(Material.TORCH)).build(), DialogBody.plainMessage(Component.text("Search"))))
                .inputs(List.of(DialogInput.text("search", 250, Component.empty(), true, "", 128, null)))
                .build())
            .type(DialogType.multiAction(List.of(
                ActionButton.builder(Component.text("Cancel", net.kyori.adventure.text.format.NamedTextColor.RED)).action(DialogAction.customClick(Key.key("smpbasics:ah.search.cancel"), null)).build(),
                ActionButton.builder(Component.text("Search", net.kyori.adventure.text.format.NamedTextColor.GREEN)).action(DialogAction.customClick(Key.key("smpbasics:ah.search.submit"), null)).build()
            ), null, 2))
        );
        player.showDialog(dialog);
    }

    private void openPriceDialog(Player player, ItemStack item) {
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("Type price"))
                .body(List.of(DialogBody.item(item).build(), DialogBody.plainMessage(Component.text("Price"))))
                .inputs(List.of(DialogInput.text("price", 250, Component.empty(), true, "", 32, null)))
                .build())
            .type(DialogType.multiAction(List.of(
                ActionButton.builder(Component.text("Continue", net.kyori.adventure.text.format.NamedTextColor.GREEN)).action(DialogAction.customClick(Key.key("smpbasics:ah.price.continue"), null)).build(),
                ActionButton.builder(Component.text("Cancel", net.kyori.adventure.text.format.NamedTextColor.RED)).action(DialogAction.customClick(Key.key("smpbasics:ah.price.cancel"), null)).build()
            ), null, 1))
        );
        player.showDialog(dialog);
    }

    private void openSellConfirmation(Player player, ItemStack item, double price) {
        pendingConfirmation.put(player.getUniqueId(), new PendingListing(item, price));
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("Are you sure you want to sell this?"))
                .body(List.of(DialogBody.item(item).build(), DialogBody.plainMessage(Component.text(formatPrice(price) + (plugin.getConfig().getBoolean("auction-house.tax.enabled", false) ? " (Tax: " + plugin.getConfig().getDouble("auction-house.tax.percentage", 0.0) + "%)" : "")))))
                .build())
            .type(DialogType.multiAction(List.of(
                ActionButton.builder(Component.text("Cancel", net.kyori.adventure.text.format.NamedTextColor.RED)).action(DialogAction.customClick(Key.key("smpbasics:ah.sell.cancel"), null)).build(),
                ActionButton.builder(Component.text("Confirm", net.kyori.adventure.text.format.NamedTextColor.GREEN)).action(DialogAction.customClick(Key.key("smpbasics:ah.sell.confirm"), null)).build()
            ), null, 2))
        );
        player.showDialog(dialog);
    }

    private record PendingListing(ItemStack item, double price) {
        private PendingListing { item = item.clone(); }
    }

    @EventHandler
    public void onAuctionDialogClick(io.papermc.paper.event.player.PlayerCustomClickEvent event) {
        if (!event.getIdentifier().namespace().equals("smpbasics")) return;
        String action = event.getIdentifier().value();
        if (!action.startsWith("ah.")) return;
        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) return;
        Player player = connection.getPlayer();
        io.papermc.paper.dialog.DialogResponseView response = event.getDialogResponseView();
        switch (action) {
            case "ah.search.submit" -> {
                String query = response == null ? "" : response.getText("search");
                boolean own = searchMode.getOrDefault(player.getUniqueId(), false);
                searchMode.remove(player.getUniqueId());
                open(player, 0, query == null ? "" : query, own);
            }
            case "ah.search.cancel" -> searchMode.remove(player.getUniqueId());
            case "ah.price.continue" -> {
                ItemStack item = pendingPriceItem.get(player.getUniqueId());
                String value = response == null ? null : response.getText("price");
                if (item == null) return;
                try {
                    double price = MoneyFeature.parseAmount(value == null ? "" : value);
                    if (!Double.isFinite(price) || price <= 0) throw new NumberFormatException();
                    openSellConfirmation(player, item, price);
                } catch (NumberFormatException ex) {
                    player.sendMessage(Component.text("Enter a valid price greater than zero."));
                    openPriceDialog(player, item);
                }
            }
            case "ah.price.cancel" -> {
                pendingPriceItem.remove(player.getUniqueId());
                open(player, 0, "", true);
            }
            case "ah.sell.confirm" -> {
                PendingListing pending = pendingConfirmation.remove(player.getUniqueId());
                pendingPriceItem.remove(player.getUniqueId());
                if (pending != null) createListingFromItem(player, pending.item(), pending.price());
            }
            case "ah.sell.cancel" -> {
                pendingConfirmation.remove(player.getUniqueId());
                pendingPriceItem.remove(player.getUniqueId());
                open(player, 0, "", true);
            }
        }
    }

    private void openInsertItem(Player player) {
        openInsertItem(player, null);
    }

    private void openInsertItem(Player player, ItemStack selected) {
        SellHolder holder = new SellHolder(selected);
        Inventory inventory = Bukkit.createInventory(holder, 9, Component.text("Insert Item"));
        holder.inventory = inventory;
        inventory.setItem(2, button(Material.RED_STAINED_GLASS_PANE, "Cancel", "Return to Your Items"));
        if (selected == null) {
            inventory.setItem(3, button(Material.GRAY_STAINED_GLASS_PANE, "Select an item", "Choose an item from your inventory below"));
            inventory.setItem(4, button(Material.GRAY_STAINED_GLASS_PANE, "Select an item", "Choose an item from your inventory below"));
            inventory.setItem(5, button(Material.GRAY_STAINED_GLASS_PANE, "Select an item", "Choose an item from your inventory below"));
        } else {
            inventory.setItem(3, button(Material.GRAY_STAINED_GLASS_PANE, "Selected item", "Your item is ready to list"));
            inventory.setItem(4, selected.clone());
            inventory.setItem(5, button(Material.GRAY_STAINED_GLASS_PANE, "Selected item", "Your item is ready to list"));
        }
        inventory.setItem(6, button(Material.LIME_STAINED_GLASS_PANE, "Continue", selected == null ? "Select an item first" : "Continue to set the price"));
        player.openInventory(inventory);
    }

    @EventHandler
    public void onInsertItemClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof SellHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClickedInventory() == event.getView().getBottomInventory()) {
            ItemStack selected = event.getCurrentItem();
            if (selected == null || selected.getType().isAir()) return;
            openInsertItem(player, selected.clone());
            return;
        }
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        if (event.getRawSlot() == 2) {
            pendingPriceItem.remove(player.getUniqueId());
            open(player, 0, "", true);
        } else if (event.getRawSlot() == 6 && holder.selected != null) {
            pendingPriceItem.put(player.getUniqueId(), holder.selected.clone());
            openPriceDialog(player, holder.selected);
        }
    }

    private void createListingFromItem(Player player, ItemStack item, double price) {
        if (!plugin.getMoneyFeature().available()) { player.sendMessage(Component.text("The configured money economy is unavailable or disabled.")); return; }
        int maxSlots = Math.max(1, plugin.getConfig().getInt("auction-house.max-listing-slots", 27));
        if (listings.values().stream().filter(l -> l.seller.equals(player.getUniqueId())).count() >= maxSlots) {
            player.sendMessage(Component.text("You can have at most " + maxSlots + " active listings."));
            open(player, 0, "", true);
            return;
        }
        if (!player.getInventory().containsAtLeast(item, item.getAmount())) {
            player.sendMessage(Component.text("You no longer have that item."));
            open(player, 0, "", true);
            return;
        }
        player.getInventory().removeItem(item.clone());
        Listing listing = new Listing(nextId++, player.getUniqueId(), player.getName(), price, item, System.currentTimeMillis());
        listings.put(listing.id, listing);
        save();
        player.sendMessage(Component.text("Listed " + item.getAmount() + "x " + displayName(item) + " for " + plugin.getMoneyFeature().format(price) + "."));
        open(player, 0, "", true);
    }

    private static final class SellHolder implements InventoryHolder {
        private final ItemStack selected;
        private Inventory inventory;
        private SellHolder(ItemStack selected) { this.selected = selected == null ? null : selected.clone(); }
        @Override public Inventory getInventory() { return inventory; }
    }

    private void load() {
        if (!dataFile.exists()) return;
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        nextId = data.getLong("next-id", 1);
        ConfigurationSection section = data.getConfigurationSection("listings");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(key);
            if (entry == null) continue;
            ItemStack item = entry.getItemStack("item");
            String seller = entry.getString("seller");
            if (item == null || seller == null) continue;
            try {
                Listing listing = new Listing(Long.parseLong(key), UUID.fromString(seller), entry.getString("seller-name", "Unknown"), entry.getDouble("price"), item, entry.getLong("created"));
                listings.put(listing.id, listing);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void save() {
        YamlConfiguration data = new YamlConfiguration();
        data.set("next-id", nextId);
        for (Listing listing : listings.values()) {
            String path = "listings." + listing.id;
            data.set(path + ".seller", listing.seller.toString());
            data.set(path + ".seller-name", listing.sellerName);
            data.set(path + ".price", listing.price);
            data.set(path + ".created", listing.created);
            data.set(path + ".item", listing.item);
        }
        try {
            data.save(dataFile);
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save Auction House data: " + exception.getMessage());
        }
    }

    private enum SortMode {
        LOWEST("Lowest Price"), HIGHEST("Highest Price"), RECENT("Recently Listed");
        private final String label;
        SortMode(String label) { this.label = label; }
    }

    private record EnchantmentMatch(String key, int level) {}

    private static final class Listing {
        private final long id;
        private final UUID seller;
        private final String sellerName;
        private final double price;
        private final ItemStack item;
        private final long created;
        private Listing(long id, UUID seller, String sellerName, double price, ItemStack item, long created) {
            this.id = id; this.seller = seller; this.sellerName = sellerName; this.price = price; this.item = item.clone(); this.created = created;
        }
    }

    private static final class AuctionHolder implements InventoryHolder {
        private final Map<Integer, Long> slotListing = new HashMap<>();
        private final String query;
        private final boolean ownOnly;
        private int page;
        private Inventory inventory;
        private AuctionHolder(int page, String query, boolean ownOnly) { this.page = page; this.query = query; this.ownOnly = ownOnly; }
        @Override public Inventory getInventory() { return inventory; }
    }
}
