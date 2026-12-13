package com.hp.commonjs;

import com.hp.commonjs.client.CommonJSClientEvents;
import com.hp.commonjs.command.CommonJSCommands;
import com.hp.commonjs.config.CommonConfigManager;
import com.hp.commonjs.net.CommonJSNetwork;
import com.hp.commonjs.net.CommonNetBinding;
import com.hp.commonjs.sync.SyncContainerStore;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * CommonJS 模组主入口（26.1.2 NeoForge）：注册网络载荷通道、服务端生命周期同步钩子、指令与客户端事件。
 */
@Mod(CommonJS.MOD_ID)
public final class CommonJS {
    public static final String MOD_ID = "commonjs";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CommonJS(IEventBus modEventBus, Dist dist) {
        CommonJSPaths.ensureDirectories();

        modEventBus.addListener(CommonJSNetwork::register);

        // 生命周期加载钩子使用 HIGH 优先级，确保在 KubeJS 的 ServerEvents.loaded / PlayerEvents.loggedIn / cloned 之前完成持久化恢复与初始化
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopped);
        NeoForge.EVENT_BUS.addListener(this::onServerTickPost);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onPlayerClone);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);

        if (dist.isClient()) {
            CommonJSClientEvents.register(modEventBus);
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        SyncContainerStore.onServerStarted(event.getServer());
    }

    private void onServerStopped(ServerStoppedEvent event) {
        SyncContainerStore.onServerStopped();
        CommonNetBinding.onServerStopped();
    }

    private void onServerTickPost(ServerTickEvent.Post event) {
        SyncContainerStore.onServerTickPost(event.getServer());
    }

    private void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            SyncContainerStore.onPlayerLoggedIn(serverPlayer);
            CommonConfigManager.onPlayerLoggedIn(serverPlayer);
        }
    }

    private void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            SyncContainerStore.onPlayerLoggedOut(serverPlayer);
            CommonNetBinding.onPlayerLoggedOut(serverPlayer.getUUID());
        }
    }

    private void onPlayerClone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer original && event.getEntity() instanceof ServerPlayer clone) {
            SyncContainerStore.onPlayerClone(original, clone);
        }
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        CommonJSCommands.register(event.getDispatcher());
    }
}
