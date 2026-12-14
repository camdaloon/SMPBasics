package com.camdaloon.smpbasics;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.keys.DialogKeys;
import io.papermc.paper.registry.keys.tags.DialogTagKeys;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class SMPBasicsBootstrap implements PluginBootstrap {
    private static final Key MENU_KEY = Key.key("smpbasics:server_options");

    @Override
    public void bootstrap(BootstrapContext context) {
        context.getLifecycleManager().registerEventHandler(
            LifecycleEvents.TAGS.postFlatten(RegistryKey.DIALOG),
            event -> event.registrar().addToTag(
                DialogTagKeys.PAUSE_SCREEN_ADDITIONS,
                Set.of(DialogKeys.create(MENU_KEY))
            )
        );

        context.getLifecycleManager().registerEventHandler(
            io.papermc.paper.registry.event.RegistryEvents.DIALOG.compose(),
            event -> event.registry().register(DialogKeys.create(MENU_KEY), builder -> {
                List<ActionButton> buttons = new ArrayList<>();
                buttons.add(button("Auction House", "auction"));
                buttons.add(button("Quick Buy", "quickbuy"));
                buttons.add(button("Shop", "shop"));
                buttons.add(button("Settings", "settings"));
                buttons.add(button("RTP", "rtp"));
                buttons.add(button("Teleport", "teleport"));
                buttons.add(button("Friends", "friends"));
                buttons.add(button("Orders", "orders"));
                buttons.add(button("Sell", "sell"));
                buttons.add(button("Shard Shop", "shardshop"));
                buttons.add(button("Stats", "stats"));
                buttons.add(button("Leaderboards", "leaderboards"));
                buttons.add(button("Pay", "pay"));

                builder
                    .base(DialogBase.builder(Component.text("Server Options"))
                        .externalTitle(Component.text("Server Options", net.kyori.adventure.text.format.NamedTextColor.GREEN))
                        .body(List.of(DialogBody.plainMessage(Component.text("Choose an option below."))))
                        .build())
                    .type(DialogType.multiAction(buttons, null, 2));
            })
        );
    }

    private static ActionButton button(String label, String action) {
        return ActionButton.builder(Component.text(label))
            .action(DialogAction.customClick(Key.key("smpbasics:" + action), null))
            .build();
    }
}
