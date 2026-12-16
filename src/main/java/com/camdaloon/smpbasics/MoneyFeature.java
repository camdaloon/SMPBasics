package com.camdaloon.smpbasics;

import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

public final class MoneyFeature {
    private final SMPBasics plugin;
    private Economy economy;

    public MoneyFeature(SMPBasics plugin) {
        this.plugin = plugin;
        refreshProvider();
        plugin.getLifecycleManager().registerEventHandler(io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents.COMMANDS, event -> {
            event.registrar().register("money", "View your money balance.", (source, args) -> {
                if (!plugin.getConfig().getBoolean("features.money", true)) {
                    source.getSender().sendMessage("The money system is disabled.");
                    return;
                }
                if (!(source.getSender() instanceof Player player)) {
                    source.getSender().sendMessage("This command can only be used by a player.");
                    return;
                }
                refreshProvider();
                if (economy == null) {
                    player.sendMessage(Component.text("No Vault-compatible economy provider is installed."));
                    return;
                }
                player.sendMessage(Component.text("Your balance: " + economy.format(economy.getBalance(player))));
            });
        });
    }

    private void refreshProvider() {
        RegisteredServiceProvider<Economy> registration = plugin.getServer().getServicesManager().getRegistration(Economy.class);
        economy = registration == null ? null : registration.getProvider();
    }
}
