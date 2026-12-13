package com.hp.commonjs;

import com.hp.commonjs.client.CommonJSClientEvents;
import com.hp.commonjs.command.CommonJSCommands;
import com.hp.commonjs.config.CommonConfigManager;
import com.hp.commonjs.net.CommonJSNetwork;
import com.hp.commonjs.net.CommonNetBinding;
import com.hp.commonjs.sync.SyncContainerStore;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

/**
 * CommonJS 模组主入口（1.20.1 Forge）：注册网络通道、服务端生命周期同步钩子、指令与客户端镜像清理。
 */
@Mod(CommonJS.MOD_ID)
public final class CommonJS {
    public static final String MOD_ID = "commonjs";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CommonJS() {
        CommonJSPaths.ensureDirectories();
        CommonJSNetwork.register();

        // 生命周期加载钩子使用 HIGH 优先级，确保在 KubeJS 的 ServerEvents.loaded / PlayerEvents.loggedIn / cloned 之前完成持久化恢复与初始化
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, this::onPlayerClone);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);

        if (FMLEnvironment.dist.isClient()) {
            CommonJSClientEvents.register();
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        SyncContainerStore.onServerStarted(event.getServer());
    }

    private void onServerStopped(ServerStoppedEvent event) {
        SyncContainerStore.onServerStopped();
        CommonNetBinding.onServerStopped();
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            SyncContainerStore.onServerTickPost(event.getServer());
        }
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
