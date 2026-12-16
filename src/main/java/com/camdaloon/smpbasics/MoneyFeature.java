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
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationTargetException;

public final class MoneyFeature {
    private final SMPBasics plugin;
    private final File dataFile;
    private YamlConfiguration data;
    private Object economy;

    public MoneyFeature(SMPBasics plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "money.yml");
        load();
        refreshProvider();
        registerVaultBridge();
        plugin.getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS, event -> {
            event.registrar().register("money", "View or administer money balances.", new BasicCommand() {
                @Override public void execute(CommandSourceStack source, String[] args) { executeMoney(source.getSender(), args); }
                @Override public Collection<String> suggest(CommandSourceStack source, String[] args) {
                    if (args.length == 1 && source.getSender().hasPermission("smpbasics.admin")) return matching(List.of("give", "add", "take", "set"), args[0]);
                    if (args.length == 2 && args.length > 1 && source.getSender().hasPermission("smpbasics.admin")) return onlineNames(args[1]);
                    if (args.length == 3 && source.getSender().hasPermission("smpbasics.admin")) return matching(List.of("100", "1k", "10k", "1m", "2.1m"), args[2]);
                    return List.of();
                }
                @Override public String permission() { return null; }
            });
            event.registrar().register("pay", "Pay another player from your money balance.", new BasicCommand() {
                @Override public void execute(CommandSourceStack source, String[] args) { executePay(source.getSender(), args); }
                @Override public Collection<String> suggest(CommandSourceStack source, String[] args) {
                    if (args.length == 1) return onlineNames(args[0]);
                    if (args.length == 2) return matching(List.of("100", "1k", "10k", "1m", "2.1m"), args[1]);
                    return List.of();
                }
            });
        });
    }

    public boolean enabled() { return plugin.getConfig().getBoolean("features.money", true); }
    public boolean usesVault() { return plugin.getConfig().getString("economy.money.provider", "internal").equalsIgnoreCase("vault"); }

    public boolean available() {
        if (!enabled()) return false;
        if (!usesVault()) return true;
        refreshProvider();
        return economy != null;
    }

    public double getBalance(UUID player) {
        if (usesVault()) {
            refreshProvider();
            return economy == null ? 0 : invokeNumber("getBalance", Bukkit.getOfflinePlayer(player));
        }
        return data.getDouble("balances." + player, 0);
    }

    public boolean has(UUID player, double amount) { return available() && amount >= 0 && getBalance(player) >= amount; }

    public boolean deposit(UUID player, double amount) {
        if (!available() || !Double.isFinite(amount) || amount <= 0) return false;
        if (usesVault()) return invokeTransaction("depositPlayer", Bukkit.getOfflinePlayer(player), amount);
        data.set("balances." + player, BigDecimal.valueOf(getBalance(player)).add(BigDecimal.valueOf(amount)).doubleValue());
        save();
        return true;
    }

    public boolean withdraw(UUID player, double amount) {
        if (!available() || !Double.isFinite(amount) || amount <= 0 || !has(player, amount)) return false;
        if (usesVault()) return invokeTransaction("withdrawPlayer", Bukkit.getOfflinePlayer(player), amount);
        data.set("balances." + player, BigDecimal.valueOf(getBalance(player)).subtract(BigDecimal.valueOf(amount)).doubleValue());
        save();
        return true;
    }

    public boolean setBalance(UUID player, double amount) {
        if (!available() || !Double.isFinite(amount) || amount < 0) return false;
        if (usesVault()) {
            refreshProvider();
            if (economy == null) return false;
            double current = invokeNumber("getBalance", Bukkit.getOfflinePlayer(player));
            double difference = amount - current;
            return difference >= 0 ? invokeTransaction("depositPlayer", Bukkit.getOfflinePlayer(player), difference) : invokeTransaction("withdrawPlayer", Bukkit.getOfflinePlayer(player), -difference);
        }
        data.set("balances." + player, amount);
        save();
        return true;
    }

    public String format(double amount) {
        BigDecimal value = BigDecimal.valueOf(amount);
        String suffix = "";
        BigDecimal abs = value.abs();
        BigDecimal divisor = BigDecimal.ONE;
        if (abs.compareTo(new BigDecimal("1000000000000")) >= 0) { divisor = new BigDecimal("1000000000000"); suffix = "t"; }
        else if (abs.compareTo(new BigDecimal("1000000000")) >= 0) { divisor = new BigDecimal("1000000000"); suffix = "b"; }
        else if (abs.compareTo(new BigDecimal("1000000")) >= 0) { divisor = new BigDecimal("1000000"); suffix = "m"; }
        else if (abs.compareTo(new BigDecimal("1000")) >= 0) { divisor = new BigDecimal("1000"); suffix = "k"; }
        BigDecimal shown = value.divide(divisor, 1, RoundingMode.HALF_UP).stripTrailingZeros();
        return "$" + shown.toPlainString() + suffix;
    }

    public static String formatCompact(double amount) {
        BigDecimal value = BigDecimal.valueOf(amount);
        BigDecimal abs = value.abs();
        BigDecimal divisor = BigDecimal.ONE;
        if (abs.compareTo(new BigDecimal("1000000000000")) >= 0) divisor = new BigDecimal("1000000000000");
        else if (abs.compareTo(new BigDecimal("1000000000")) >= 0) divisor = new BigDecimal("1000000000");
        else if (abs.compareTo(new BigDecimal("1000000")) >= 0) divisor = new BigDecimal("1000000");
        else if (abs.compareTo(new BigDecimal("1000")) >= 0) divisor = new BigDecimal("1000");
        return value.divide(divisor, 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    public static String formatPlain(double amount) { return BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString(); }

    public static double parseAmount(String input) {
        String value = input.trim().toLowerCase(Locale.ROOT).replace(",", "");
        BigDecimal multiplier = BigDecimal.ONE;
        if (value.endsWith("k")) { multiplier = BigDecimal.valueOf(1_000); value = value.substring(0, value.length() - 1); }
        else if (value.endsWith("m")) { multiplier = BigDecimal.valueOf(1_000_000); value = value.substring(0, value.length() - 1); }
        else if (value.endsWith("b")) { multiplier = BigDecimal.valueOf(1_000_000_000); value = value.substring(0, value.length() - 1); }
        else if (value.endsWith("t")) { multiplier = BigDecimal.valueOf(1_000_000_000_000L); value = value.substring(0, value.length() - 1); }
        return new BigDecimal(value).multiply(multiplier).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private void executeMoney(org.bukkit.command.CommandSender sender, String[] args) {
        if (!enabled()) { sender.sendMessage("The money system is disabled."); return; }
        if (args.length == 0 && sender instanceof Player player) {
            if (!available()) { sender.sendMessage("The configured Vault economy provider is unavailable."); return; }
            sender.sendMessage(Component.text("Your balance: " + format(getBalance(player.getUniqueId()))));
            return;
        }
        if (args.length == 3 && sender.hasPermission("smpbasics.admin")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage("That player must be online."); return; }
            double amount;
            try { amount = parseAmount(args[2]); } catch (NumberFormatException ex) { sender.sendMessage("Enter a valid amount."); return; }
            boolean changed = switch (args[0].toLowerCase(Locale.ROOT)) {
                case "give", "add" -> deposit(target.getUniqueId(), amount);
                case "take" -> withdraw(target.getUniqueId(), amount);
                case "set" -> setBalance(target.getUniqueId(), amount);
                default -> false;
            };
            if (!changed) { sender.sendMessage("Could not update that balance. Check the amount and economy provider."); return; }
            sender.sendMessage("Updated " + target.getName() + "'s balance to " + format(getBalance(target.getUniqueId())) + ".");
            target.sendMessage(Component.text("Your balance is now " + format(getBalance(target.getUniqueId())) + "."));
            return;
        }
        sender.sendMessage("Usage: /money | /money give <player> <amount> | /money add <player> <amount> | /money take <player> <amount> | /money set <player> <amount>");
    }

    private void executePay(org.bukkit.command.CommandSender sender, String[] args) {
        if (!(sender instanceof Player payer)) { sender.sendMessage("Only players can use /pay."); return; }
        if (!available()) { payer.sendMessage("The money economy is disabled or unavailable."); return; }
        if (args.length != 2) { payer.sendMessage("Usage: /pay <username> <amount>"); return; }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) { payer.sendMessage("That player must be online."); return; }
        if (target.equals(payer)) { payer.sendMessage("You cannot pay yourself."); return; }
        double amount;
        try { amount = parseAmount(args[1]); } catch (NumberFormatException ex) { payer.sendMessage("Enter a valid amount."); return; }
        if (!Double.isFinite(amount) || amount <= 0) { payer.sendMessage("Amount must be greater than zero."); return; }
        if (!withdraw(payer.getUniqueId(), amount)) { payer.sendMessage("You do not have enough money or the payment failed."); return; }
        if (!deposit(target.getUniqueId(), amount)) {
            deposit(payer.getUniqueId(), amount);
            payer.sendMessage("Payment failed. Your money was returned.");
            return;
        }
        payer.sendMessage(Component.text("You paid " + target.getName() + " " + format(amount) + "."));
        target.sendMessage(Component.text(payer.getName() + " paid you " + format(amount) + "."));
    }

    private Collection<String> onlineNames(String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> names = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) if (player.getName().toLowerCase(Locale.ROOT).startsWith(lower)) names.add(player.getName());
        return names;
    }

    private Collection<String> matching(Collection<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }


    private void registerVaultBridge() {
        if (usesVault() || !enabled()) return;
        try {
            org.bukkit.plugin.Plugin vault = plugin.getServer().getPluginManager().getPlugin("Vault");
            if (vault == null || !vault.isEnabled()) return;
            ClassLoader loader = vault.getClass().getClassLoader();
            Class<?> economyApi = loader.loadClass("net.milkbowl.vault.economy.Economy");
            Object bridge = Proxy.newProxyInstance(loader, new Class<?>[]{economyApi}, (proxy, method, args) -> {
                String name = method.getName();
                Object[] values = args == null ? new Object[0] : args;
                if (name.equals("toString")) return "SMPBasics internal Vault economy bridge";
                if (name.equals("hashCode")) return System.identityHashCode(proxy);
                if (name.equals("equals")) return proxy == values[0];
                if (name.equals("isEnabled")) return enabled() && !usesVault();
                if (name.equals("getName")) return "SMPBasics";
                if (name.equals("hasBankSupport")) return false;
                if (name.equals("fractionalDigits")) return 2;
                if (name.equals("currencyNamePlural")) return "dollars";
                if (name.equals("currencyNameSingular")) return "dollar";
                if (name.equals("format")) return "$" + format(((Number) values[0]).doubleValue()).substring(1);
                if (name.equals("hasAccount") || name.equals("has")) {
                    UUID id = vaultPlayerId(values[0]);
                    return id != null && (name.equals("hasAccount") || getBalance(id) >= ((Number) values[1]).doubleValue());
                }
                if (name.equals("getBalance")) {
                    UUID id = vaultPlayerId(values[0]);
                    return id == null ? 0.0 : getBalance(id);
                }
                if (name.equals("depositPlayer") || name.equals("withdrawPlayer")) {
                    UUID id = vaultPlayerId(values[0]);
                    double amount = ((Number) values[1]).doubleValue();
                    boolean success = id != null && (name.equals("depositPlayer") ? deposit(id, amount) : withdraw(id, amount));
                    double balance = id == null ? 0.0 : getBalance(id);
                    return vaultResponse(loader, amount, balance, success);
                }
                if (name.equals("createPlayerAccount")) return true;
                if (name.equals("getBanks")) return java.util.Collections.emptyList();
                if (name.equals("createBank") || name.equals("deleteBank") || name.startsWith("bank") || name.equals("isBankOwner") || name.equals("isBankMember")) {
                    if (name.equals("bankBalance") || name.equals("bankHas") || name.equals("bankWithdraw") || name.equals("bankDeposit")) return vaultResponse(loader, 0.0, 0.0, false);
                    if (name.equals("bankBalance")) return 0.0;
                    return false;
                }
                Class<?> result = method.getReturnType();
                if (result == boolean.class) return false;
                if (result == int.class) return -1;
                if (result == double.class) return 0.0;
                return null;
            });
            Class<?> priorityClass = loader.loadClass("org.bukkit.plugin.ServicePriority");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object priority = Enum.valueOf((Class<? extends Enum>) priorityClass.asSubclass(Enum.class), "High");
            plugin.getServer().getServicesManager().getClass()
                .getMethod("register", Class.class, Object.class, org.bukkit.plugin.Plugin.class, priorityClass)
                .invoke(plugin.getServer().getServicesManager(), economyApi, bridge, plugin, priority);
            plugin.getLogger().info("Registered SMPBasics built-in money with Vault.");
        } catch (ReflectiveOperationException exception) {
            plugin.getLogger().warning("Could not expose the built-in money economy to Vault: " + exception.getMessage());
        }
    }

    private UUID vaultPlayerId(Object value) {
        if (value instanceof org.bukkit.OfflinePlayer player) return player.getUniqueId();
        if (value instanceof String playerName) {
            org.bukkit.OfflinePlayer player = Bukkit.getOfflinePlayer(playerName);
            return player.getUniqueId();
        }
        return null;
    }

    private Object vaultResponse(ClassLoader loader, double amount, double balance, boolean success) throws ReflectiveOperationException {
        Class<?> responseClass = loader.loadClass("net.milkbowl.vault.economy.EconomyResponse");
        Class<?> typeClass = loader.loadClass("net.milkbowl.vault.economy.EconomyResponse$ResponseType");
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object type = Enum.valueOf((Class<? extends Enum>) typeClass.asSubclass(Enum.class), success ? "SUCCESS" : "FAILURE");
        return responseClass.getConstructor(double.class, double.class, typeClass, String.class)
            .newInstance(amount, balance, type, success ? "" : "Transaction failed");
    }

    private void refreshProvider() {
        if (!usesVault()) { economy = null; return; }
        try {
            org.bukkit.plugin.Plugin vault = plugin.getServer().getPluginManager().getPlugin("Vault");
            if (vault == null || !vault.isEnabled()) { economy = null; return; }
            Class<?> economyClass = vault.getClass().getClassLoader().loadClass("net.milkbowl.vault.economy.Economy");
            Object registration = plugin.getServer().getServicesManager().getRegistration((Class) economyClass);
            economy = registration == null ? null : registration.getClass().getMethod("getProvider").invoke(registration);
        } catch (ReflectiveOperationException exception) {
            economy = null;
            plugin.getLogger().warning("Could not connect to the Vault economy provider: " + exception.getMessage());
        }
    }

    private double invokeNumber(String method, Object player) {
        try { return ((Number) economy.getClass().getMethod(method, org.bukkit.OfflinePlayer.class).invoke(economy, player)).doubleValue(); }
        catch (ReflectiveOperationException exception) { plugin.getLogger().warning("Vault economy call failed: " + exception.getMessage()); return 0; }
    }

    private boolean invokeTransaction(String method, Object player, double amount) {
        try {
            Object response = economy.getClass().getMethod(method, org.bukkit.OfflinePlayer.class, double.class).invoke(economy, player, amount);
            return (boolean) response.getClass().getMethod("transactionSuccess").invoke(response);
        } catch (ReflectiveOperationException exception) { plugin.getLogger().warning("Vault economy transaction failed: " + exception.getMessage()); return false; }
    }

    private void load() { data = dataFile.exists() ? YamlConfiguration.loadConfiguration(dataFile) : new YamlConfiguration(); }
    private void save() {
        try { data.save(dataFile); }
        catch (IOException exception) { plugin.getLogger().severe("Could not save money data: " + exception.getMessage()); }
    }
}