package com.camdaloon.smpbasics;

import io.papermc.paper.event.player.PlayerCustomClickEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.connection.PlayerGameConnection;
import net.kyori.adventure.text.minimessage.MiniMessage;
import io.papermc.paper.dialog.Dialog;
import org.bukkit.command.CommandSender;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

public final class SMPBasics extends JavaPlugin implements Listener {
    private static final String PREFIX = "smpbasics:";
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private AuctionHouseFeature auctionHouse;
    private ShardFeature shardFeature;
    private MoneyFeature moneyFeature;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        auctionHouse = new AuctionHouseFeature(this);
        auctionHouse.registerCommands();
        shardFeature = new ShardFeature(this);
        moneyFeature = new MoneyFeature(this);
        if (getServer().getPluginManager().getPermission("smpbasics.admin") == null) {
            getServer().getPluginManager().addPermission(new Permission("smpbasics.admin", PermissionDefault.OP));
        }
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            event.registrar().register("smp", "Opens the SMPBasics menu.", (source, args) -> {
                CommandSender sender = source.getSender();
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("This command can only be used by a player.");
                    return;
                }
                if (!getConfig().getBoolean("features.main-menu", true)) {
                    player.sendMessage(Component.text("The SMPBasics menu is currently disabled."));
                    return;
                }
                openMainMenu(player);
            });
            event.registrar().register("smpbasics", "SMPBasics administration command.", new BasicCommand() {
                @Override
                public void execute(io.papermc.paper.command.brigadier.CommandSourceStack source, String[] args) {
                    CommandSender sender = source.getSender();
                    if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                        reloadConfig();
                        sender.sendMessage(Component.text("SMPBasics configuration reloaded."));
                        return;
                    }
                    sender.sendMessage(Component.text("Usage: /smpbasics reload"));
                }

                @Override
                public String permission() {
                    return "smpbasics.admin";
                }
            });
        });
        getLogger().info("SMPBasics v" + getPluginMeta().getVersion() + " enabled.");
    }


    public MoneyFeature getMoneyFeature() {\n        return moneyFeature;\n    }\n\n    public ShardFeature getShardFeature() {\n        return shardFeature;\n    }\n\n    private void openMainMenu(Player player) {
        List<ActionButton> buttons = new ArrayList<>();
        addButton(buttons, "Auction House", "auction-house", "auction", "Browse player listings and manage your auctions.");
        addButton(buttons, "Quick Buy", "quick-buy", "quickbuy", "Configure quick purchases from auction listings.");
        addButton(buttons, "Shop", "shop", "shop", "Browse the server shop.");
        addButton(buttons, "Settings", "settings", "settings", "Customize your SMPBasics experience.");
        addButton(buttons, "RTP", "rtp", "rtp", "Random teleport options.");
        addButton(buttons, "Teleport", "tpa", "teleport", "Teleport requests and player teleport options.");
        addButton(buttons, "Friends", "friends", "friends", "Manage your friends.");
        addButton(buttons, "Orders", "orders", "orders", "View your active orders.");
        addButton(buttons, "Sell", "sell", "sell", "Sell items.");
        addButton(buttons, "Shard Shop", "shard-shop", "shardshop", "Browse shard purchases.");
        addButton(buttons, "Stats", "stats", "stats", "View your player statistics.");
        addButton(buttons, "Leaderboards", "leaderboards", "leaderboards", "View server leaderboards.");
        addButton(buttons, "Pay", "pay", "pay", "Send currency to another player.");

        if (buttons.isEmpty()) {
            buttons.add(button("No features enabled", "disabled", "Enable menu features in config.yml."));
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(text(getConfig().getString("menu.title", "<gold><bold>Server Options")))
                .body(List.of(DialogBody.plainMessage(text(getConfig().getString("menu.subtitle", "<gray>Choose an option below.")))))
                .build())
            .type(DialogType.multiAction(buttons, null, 2))
        );
        player.showDialog(dialog);
    }

    private void addButton(List<ActionButton> buttons, String label, String feature, String action, String description) {
        if (getConfig().getBoolean("features." + feature, false)) {
            buttons.add(button(label, action, description));
        }
    }

    private ActionButton button(String label, String action, String description) {
        return ActionButton.builder(Component.text(label))
            .tooltip(Component.text(description))
            .action(DialogAction.customClick(Key.key(PREFIX + action), null))
            .build();
    }

    private Component text(String value) {
        return miniMessage.deserialize(value);
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        String namespace = event.getIdentifier().namespace();
        if (!namespace.equals("smpbasics")) {
            return;
        }

        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) {
            return;
        }
        Player player = connection.getPlayer();
        String action = event.getIdentifier().value();

        switch (action) {
            case "auction" -> auctionHouse.open(player, 0, "", false);
            case "quickbuy" -> openInformation(player, "Quick Buy", "The Quick Buy screen is ready for interface testing. Item selection and automatic cheapest-listing purchases will be added in a later build.");
            case "shop" -> openInformation(player, "Shop", "The Shop screen is ready for interface testing. Server-configured shop purchases will be added in a later build.");
            case "settings" -> openSettings(player);
            case "rtp" -> openInformation(player, "Random Teleport", "RTP functionality will be added in a later build.");
            case "teleport" -> openInformation(player, "Teleport", "TPA functionality will be added in a later build.");
            case "friends" -> openInformation(player, "Friends", "Friends functionality will be added in a later build.");
            case "orders" -> openInformation(player, "Orders", "Orders functionality will be added in a later build.");
            case "sell" -> openInformation(player, "Sell", "Selling functionality will be added in a later build.");
            case "shardshop" -> openInformation(player, "Shard Shop", "Shard Shop functionality will be added in a later build.");
            case "stats" -> openInformation(player, "Stats", "Player statistics will be added in a later build.");
            case "leaderboards" -> openInformation(player, "Leaderboards", "Leaderboards will be added in a later build.");
            case "pay" -> openInformation(player, "Pay", "Player payments will be added in a later build.");
            case "settings-scoreboard" -> openInformation(player, "Scoreboard", "Scoreboard customization will be added in a later build.");
            case "settings-visibility" -> openInformation(player, "Visibility", "Visibility settings will be added in a later build.");
            case "back" -> openMainMenu(player);
        }
    }

    private void openSettings(Player player) {
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button("Scoreboard", "settings-scoreboard", "Scoreboard display options."));
        buttons.add(button("Visibility", "settings-visibility", "Player visibility options."));
        buttons.add(button("Back", "back", "Return to Server Options."));
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("Settings"))
                .body(List.of(DialogBody.plainMessage(Component.text("Customize your server experience."))))
                .build())
            .type(DialogType.multiAction(buttons, null, 2))
        );
        player.showDialog(dialog);
    }

    private void openInformation(Player player, String title, String message) {
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text(title))
                .body(List.of(DialogBody.plainMessage(Component.text(message))))
                .build())
            .type(DialogType.notice(ActionButton.builder(Component.text("Back to Server Options"))
                .action(DialogAction.customClick(Key.key(PREFIX + "back"), null))
                .build()))
        );
        player.showDialog(dialog);
    }
}
