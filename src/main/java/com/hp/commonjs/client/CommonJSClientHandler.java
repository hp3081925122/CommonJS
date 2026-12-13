package com.hp.commonjs.client;

import com.hp.commonjs.config.CommonConfigManager;
import com.hp.commonjs.net.CommonNetBinding;
import com.hp.commonjs.net.payload.ConfigSyncPayload;
import com.hp.commonjs.net.payload.ReloadClientPayload;
import com.hp.commonjs.net.payload.RpcS2CPayload;
import com.hp.commonjs.net.payload.SyncDeltaPayload;
import com.hp.commonjs.net.payload.SyncFullPayload;
import com.hp.commonjs.sync.SyncContainerStore;
import dev.latvian.mods.kubejs.client.KubeJSClient;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * 仅在客户端执行的网络载荷接收器与客户端状态清理逻辑（隔离客户端类引用以保护专用服务端）。
 */
public final class CommonJSClientHandler {
    private CommonJSClientHandler() {
    }

    private static @Nullable HolderLookup.Provider clientRegistries() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            return mc.level.registryAccess();
        }
        if (mc.getConnection() != null) {
            return mc.getConnection().registryAccess();
        }
        return null;
    }

    public static void handleSyncFull(SyncFullPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> SyncContainerStore.applyClientFullSync(
                payload.globalEntries(),
                payload.playerEntries(),
                clientRegistries()
        ));
    }

    public static void handleSyncDelta(SyncDeltaPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> SyncContainerStore.applyClientDeltaSync(
                payload.scope(),
                payload.entries(),
                clientRegistries()
        ));
    }

    public static void handleConfigSync(ConfigSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> CommonConfigManager.applyClientSync(payload.configs(), clientRegistries()));
    }

    public static void handleRpcS2C(RpcS2CPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> CommonNetBinding.dispatchClientRpc(payload.channel(), payload.data(), clientRegistries()));
    }

    public static void handleReloadClient(ReloadClientPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(KubeJSClient::reloadClientScripts);
    }

    public static @Nullable HolderLookup.Provider getClientRegistries() {
        return clientRegistries();
    }
}
