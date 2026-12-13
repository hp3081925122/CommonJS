package com.hp.commonjs.client;

import com.hp.commonjs.config.CommonConfigManager;
import com.hp.commonjs.net.CommonNetBinding;
import com.hp.commonjs.net.packet.ConfigSyncPacket;
import com.hp.commonjs.net.packet.ReloadClientPacket;
import com.hp.commonjs.net.packet.RpcS2CPacket;
import com.hp.commonjs.net.packet.SyncDeltaPacket;
import com.hp.commonjs.net.packet.SyncFullPacket;
import com.hp.commonjs.sync.SyncContainerStore;
import dev.latvian.mods.kubejs.client.KubeJSClient;

/**
 * 仅在客户端执行的网络包接收器（与服务端类隔离，防止专用服务端误加载客户端类）。
 */
public final class CommonJSClientHandler {
    private CommonJSClientHandler() {
    }

    public static void handleSyncFull(SyncFullPacket packet) {
        SyncContainerStore.applyClientFullSync(packet.globalEntries(), packet.playerEntries());
    }

    public static void handleSyncDelta(SyncDeltaPacket packet) {
        SyncContainerStore.applyClientDeltaSync(packet.scope(), packet.entries());
    }

    public static void handleConfigSync(ConfigSyncPacket packet) {
        CommonConfigManager.applyClientSync(packet.configs());
    }

    public static void handleRpcS2C(RpcS2CPacket packet) {
        CommonNetBinding.dispatchClientRpc(packet.channel(), packet.data());
    }

    public static void handleReloadClient(ReloadClientPacket packet) {
        KubeJSClient.reloadClientScripts();
    }
}
