package com.camdaloon.smpbasics;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.UUID;

public final class ShardFeature {
    private final SMPBasics plugin;
    private final File dataFile;
    private YamlConfiguration data;

    public ShardFeature(SMPBasics plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "shards.yml");
        load();
        registerCommands();
    }

    public double getBalance(UUID player) {
        return data.getDouble("balances." + player, 0);
    }

    public boolean deposit(UUID player, double amount) {
        if (!enabled() || !Double.isFinite(amount) || amount <= 0) return false;
        data.set("balances." + player, BigDecimal.valueOf(getBalance(player)).add(BigDecimal.valueOf(amount)).doubleValue());
        save();
        return true;
    }

    public boolean withdraw(UUID player, double amount) {
        if (!enabled() || !Double.isFinite(amount) || amount <= 0 || getBalance(player) < amount) return false;
        data.set("balances." + player, BigDecimal.valueOf(getBalance(player)).subtract(BigDecimal.valueOf(amount)).doubleValue());
        save();
        return true;
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("features.shards", true);
    }

    private void registerCommands() {
        plugin.getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS, event -> {
            event.registrar().register("shards", "View your shard balance or manage shards.", (source, args) -> {
                if (!enabled()) {
                    source.getSender().sendMessage("The shard system is disabled.");
                    return;
                }
                if (args.length == 0 && source.getSender() instanceof Player player) {
                    player.sendMessage(Component.text("Your shard balance: " + getBalance(player.getUniqueId())));
                    return;
                }
                if (args.length == 3 && source.getSender().hasPermission("smpbasics.admin")) {
                    Player target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        source.getSender().sendMessage("That player must be online.");
                        return;
                    }
                    double amount;
                    try {
                        amount = Double.parseDouble(args[2]);
                    } catch (NumberFormatException ex) {
                        source.getSender().sendMessage("Enter a valid amount.");
                        return;
                    }
                    if (!Double.isFinite(amount) || amount <= 0) {
                        source.getSender().sendMessage("Amount must be greater than zero.");
                        return;
                    }
                    boolean changed = switch (args[0].toLowerCase()) {
                        case "give" -> deposit(target.getUniqueId(), amount);
                        case "take" -> withdraw(target.getUniqueId(), amount);
                        case "set" -> setBalance(target.getUniqueId(), amount);
                        default -> false;
                    };
                    if (!changed) {
                        source.getSender().sendMessage("Could not update that shard balance.");
                        return;
                    }
                    source.getSender().sendMessage("Updated " + target.getName() + "'s shard balance.");
                    target.sendMessage(Component.text("Your shard balance is now " + getBalance(target.getUniqueId()) + "."));
                    return;
                }
                source.getSender().sendMessage("Usage: /shards | /shards give <player> <amount> | /shards take <player> <amount> | /shards set <player> <amount>");
            });
        });
    }

    private boolean setBalance(UUID player, double amount) {
        if (!enabled() || !Double.isFinite(amount) || amount < 0) return false;
        data.set("balances." + player, amount);
        save();
        return true;
    }

    private void load() {
        if (!dataFile.exists()) {
            data = new YamlConfiguration();
            return;
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
    }

    private void save() {
        try {
            data.save(dataFile);
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save shard data: " + exception.getMessage());
        }
    }
}
