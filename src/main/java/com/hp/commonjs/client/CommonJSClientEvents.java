package com.hp.commonjs.client;

import com.hp.commonjs.config.CommonConfigManager;
import com.hp.commonjs.sync.SyncContainerStore;
import com.mojang.brigadier.CommandDispatcher;
import dev.latvian.mods.kubejs.client.KubeJSClient;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.common.MinecraftForge;

/**
 * 仅在客户端物理端注册的事件与客户端指令（退出存档自动清理同步镜像，防止串存档脏数据）。
 */
public final class CommonJSClientEvents {
    private CommonJSClientEvents() {
    }

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(CommonJSClientEvents::onClientLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(CommonJSClientEvents::onRegisterClientCommands);
    }

    private static void onClientLoggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        SyncContainerStore.onClientLoggedOut();
        CommonConfigManager.onClientLoggedOut();
    }

    private static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("commonjs_client")
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            KubeJSClient.reloadClientScripts();
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("command.commonjs.reload_client.success"),
                                    false
                            );
                            return 1;
                        }))
        );
    }
}
