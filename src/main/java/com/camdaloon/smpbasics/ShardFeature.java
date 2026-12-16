package com.camdaloon.smpbasics;

import net.kyori.adventure.text.Component;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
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

    public double getBalance(UUID player) { return data.getDouble("balances." + player, 0); }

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

    private boolean enabled() { return plugin.getConfig().getBoolean("features.shards", true); }

    private void registerCommands() {
        plugin.getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS, event ->
            event.registrar().register("shards", "View or administer shard balances.", new BasicCommand() {
                @Override public void execute(CommandSourceStack source, String[] args) { executeShards(source.getSender(), args); }
                @Override public Collection<String> suggest(CommandSourceStack source, String[] args) {
                    if (args.length == 1 && source.getSender().hasPermission("smpbasics.admin")) return options(List.of("give", "take", "set"), args[0]);
                    if (args.length == 2 && source.getSender().hasPermission("smpbasics.admin")) {
                        String prefix = args[1].toLowerCase(Locale.ROOT);
                        return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
                    }
                    if (args.length == 3 && source.getSender().hasPermission("smpbasics.admin")) return options(List.of("100", "1k", "10k", "1m"), args[2]);
                    return List.of();
                }
            })
        );
    }

    private void executeShards(org.bukkit.command.CommandSender sender, String[] args) {
        if (!enabled()) { sender.sendMessage("The shard system is disabled."); return; }
        if (args.length == 0 && sender instanceof Player player) {
            sender.sendMessage("Your shard balance: " + MoneyFeature.formatCompact(getBalance(player.getUniqueId())));
            return;
        }
        if (args.length == 3 && sender.hasPermission("smpbasics.admin")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage("That player must be online."); return; }
            double amount;
            try { amount = MoneyFeature.parseAmount(args[2]); }
            catch (NumberFormatException ex) { sender.sendMessage("Enter a valid amount."); return; }
            boolean changed = switch (args[0].toLowerCase(Locale.ROOT)) {
                case "give" -> deposit(target.getUniqueId(), amount);
                case "take" -> withdraw(target.getUniqueId(), amount);
                case "set" -> setBalance(target.getUniqueId(), amount);
                default -> false;
            };
            if (!changed) { sender.sendMessage("Could not update that shard balance. Check the amount."); return; }
            sender.sendMessage("Updated " + target.getName() + "'s shard balance to " + MoneyFeature.formatCompact(getBalance(target.getUniqueId())) + ".");
            target.sendMessage(Component.text("Your shard balance is now " + MoneyFeature.formatCompact(getBalance(target.getUniqueId())) + "."));
            return;
        }
        sender.sendMessage("Usage: /shards | /shards give <player> <amount> | /shards take <player> <amount> | /shards set <player> <amount>");
    }

    private Collection<String> options(Collection<String> values, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return values.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }

    private boolean setBalance(UUID player, double amount) {
        if (!enabled() || !Double.isFinite(amount) || amount < 0) return false;
        data.set("balances." + player, amount);
        save();
        return true;
    }

    private void load() { data = dataFile.exists() ? YamlConfiguration.loadConfiguration(dataFile) : new YamlConfiguration(); }
    private void save() {
        try { data.save(dataFile); }
        catch (IOException exception) { plugin.getLogger().severe("Could not save shard data: " + exception.getMessage()); }
    }
}