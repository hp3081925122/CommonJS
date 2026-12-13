package com.hp.commonjs.client;

import com.hp.commonjs.config.CommonConfigManager;
import com.hp.commonjs.net.payload.ConfigSyncPayload;
import com.hp.commonjs.net.payload.ReloadClientPayload;
import com.hp.commonjs.net.payload.RpcS2CPayload;
import com.hp.commonjs.net.payload.SyncDeltaPayload;
import com.hp.commonjs.net.payload.SyncFullPayload;
import com.hp.commonjs.sync.SyncContainerStore;
import com.mojang.brigadier.CommandDispatcher;
import dev.latvian.mods.kubejs.client.KubeJSClient;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 仅在客户端物理端注册的事件、客户端载荷处理器与客户端指令（退出存档自动清理同步镜像，防止串存档脏数据）。
 */
public final class CommonJSClientEvents {
    private CommonJSClientEvents() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(CommonJSClientEvents::onRegisterClientPayloads);
        NeoForge.EVENT_BUS.addListener(CommonJSClientEvents::onClientLoggedOut);
        NeoForge.EVENT_BUS.addListener(CommonJSClientEvents::onRegisterClientCommands);
    }

    private static void onRegisterClientPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(SyncFullPayload.TYPE, CommonJSClientHandler::handleSyncFull);
        event.register(SyncDeltaPayload.TYPE, CommonJSClientHandler::handleSyncDelta);
        event.register(ConfigSyncPayload.TYPE, CommonJSClientHandler::handleConfigSync);
        event.register(RpcS2CPayload.TYPE, CommonJSClientHandler::handleRpcS2C);
        event.register(ReloadClientPayload.TYPE, CommonJSClientHandler::handleReloadClient);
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
