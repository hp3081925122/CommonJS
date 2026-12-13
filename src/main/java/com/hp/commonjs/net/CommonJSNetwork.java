package com.hp.commonjs.net;

import com.hp.commonjs.CommonJS;
import com.hp.commonjs.client.CommonJSClientHandler;
import com.hp.commonjs.net.payload.ConfigSyncPayload;
import com.hp.commonjs.net.payload.ReloadClientPayload;
import com.hp.commonjs.net.payload.RpcC2SPayload;
import com.hp.commonjs.net.payload.RpcS2CPayload;
import com.hp.commonjs.net.payload.SyncDeltaPayload;
import com.hp.commonjs.net.payload.SyncFullPayload;
import com.hp.commonjs.sync.SyncScope;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.Map;

/**
 * CommonJS NeoForge 1.21.1 网络注册与分发入口。
 */
public final class CommonJSNetwork {
    public static final String PROTOCOL_VERSION = "1";

    private CommonJSNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(CommonJS.MOD_ID).versioned(PROTOCOL_VERSION);

        registrar.playToClient(
                SyncFullPayload.TYPE,
                SyncFullPayload.STREAM_CODEC,
                CommonJSClientHandler::handleSyncFull
        );
        registrar.playToClient(
                SyncDeltaPayload.TYPE,
                SyncDeltaPayload.STREAM_CODEC,
                CommonJSClientHandler::handleSyncDelta
        );
        registrar.playToClient(
                ConfigSyncPayload.TYPE,
                ConfigSyncPayload.STREAM_CODEC,
                CommonJSClientHandler::handleConfigSync
        );
        registrar.playToClient(
                RpcS2CPayload.TYPE,
                RpcS2CPayload.STREAM_CODEC,
                CommonJSClientHandler::handleRpcS2C
        );
        registrar.playToClient(
                ReloadClientPayload.TYPE,
                ReloadClientPayload.STREAM_CODEC,
                CommonJSClientHandler::handleReloadClient
        );
        registrar.playToServer(
                RpcC2SPayload.TYPE,
                RpcC2SPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer serverPlayer) {
                        CommonNetBinding.dispatchServerRpc(serverPlayer, payload.channel(), payload.data());
                    }
                })
        );
    }

    public static void sendSyncFullToPlayer(
            ServerPlayer player,
            Map<String, CompoundTag> globalEntries,
            Map<String, CompoundTag> playerEntries
    ) {
        PacketDistributor.sendToPlayer(player, new SyncFullPayload(globalEntries, playerEntries));
    }

    public static void sendSyncDeltaToAll(
            MinecraftServer server,
            SyncScope scope,
            Map<String, CompoundTag> entries
    ) {
        if (entries.isEmpty() || server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        PacketDistributor.sendToAllPlayers(new SyncDeltaPayload(scope, entries));
    }

    public static void sendSyncDeltaToPlayer(
            ServerPlayer player,
            SyncScope scope,
            Map<String, CompoundTag> entries
    ) {
        if (entries.isEmpty()) {
            return;
        }
        PacketDistributor.sendToPlayer(player, new SyncDeltaPayload(scope, entries));
    }

    public static void sendConfigSyncToPlayer(ServerPlayer player, Map<String, CompoundTag> configs) {
        if (configs.isEmpty()) {
            return;
        }
        PacketDistributor.sendToPlayer(player, new ConfigSyncPayload(configs));
    }

    public static void sendConfigSyncToAll(MinecraftServer server, Map<String, CompoundTag> configs) {
        if (configs.isEmpty() || server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        PacketDistributor.sendToAllPlayers(new ConfigSyncPayload(configs));
    }

    public static void sendRpcToServer(String channel, CompoundTag data) {
        PacketDistributor.sendToServer(new RpcC2SPayload(channel, data));
    }

    public static void sendRpcToPlayer(ServerPlayer player, String channel, CompoundTag data) {
        PacketDistributor.sendToPlayer(player, new RpcS2CPayload(channel, data));
    }

    public static void sendRpcToAll(MinecraftServer server, String channel, CompoundTag data) {
        if (server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        PacketDistributor.sendToAllPlayers(new RpcS2CPayload(channel, data));
    }

    public static void sendRpcToDimension(ServerLevel level, String channel, CompoundTag data) {
        PacketDistributor.sendToPlayersInDimension(level, new RpcS2CPayload(channel, data));
    }

    public static void sendRpcToTracking(Entity entity, String channel, CompoundTag data) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, new RpcS2CPayload(channel, data));
    }

    public static void sendReloadClientToAll(MinecraftServer server) {
        if (server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        PacketDistributor.sendToAllPlayers(ReloadClientPayload.INSTANCE);
    }
}
