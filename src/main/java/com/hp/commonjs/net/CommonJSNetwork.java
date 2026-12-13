package com.hp.commonjs.net;

import com.hp.commonjs.CommonJS;
import com.hp.commonjs.client.CommonJSClientHandler;
import com.hp.commonjs.net.packet.ConfigSyncPacket;
import com.hp.commonjs.net.packet.ReloadClientPacket;
import com.hp.commonjs.net.packet.RpcC2SPacket;
import com.hp.commonjs.net.packet.RpcS2CPacket;
import com.hp.commonjs.net.packet.SyncDeltaPacket;
import com.hp.commonjs.net.packet.SyncFullPacket;
import com.hp.commonjs.sync.SyncScope;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * CommonJS Forge 1.20.1 网络注册与分发入口（基于 SimpleChannel）。
 */
public final class CommonJSNetwork {
    public static final String PROTOCOL_VERSION = "1";

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(CommonJS.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static boolean registered = false;

    private CommonJSNetwork() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        int id = 0;

        CHANNEL.registerMessage(
                id++,
                SyncFullPacket.class,
                SyncFullPacket::encode,
                SyncFullPacket::decode,
                (pkt, ctxSup) -> handleClient(ctxSup, () -> CommonJSClientHandler.handleSyncFull(pkt)),
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                SyncDeltaPacket.class,
                SyncDeltaPacket::encode,
                SyncDeltaPacket::decode,
                (pkt, ctxSup) -> handleClient(ctxSup, () -> CommonJSClientHandler.handleSyncDelta(pkt)),
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                ConfigSyncPacket.class,
                ConfigSyncPacket::encode,
                ConfigSyncPacket::decode,
                (pkt, ctxSup) -> handleClient(ctxSup, () -> CommonJSClientHandler.handleConfigSync(pkt)),
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                RpcS2CPacket.class,
                RpcS2CPacket::encode,
                RpcS2CPacket::decode,
                (pkt, ctxSup) -> handleClient(ctxSup, () -> CommonJSClientHandler.handleRpcS2C(pkt)),
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                ReloadClientPacket.class,
                ReloadClientPacket::encode,
                ReloadClientPacket::decode,
                (pkt, ctxSup) -> handleClient(ctxSup, () -> CommonJSClientHandler.handleReloadClient(pkt)),
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
        CHANNEL.registerMessage(
                id++,
                RpcC2SPacket.class,
                RpcC2SPacket::encode,
                RpcC2SPacket::decode,
                (pkt, ctxSup) -> {
                    NetworkEvent.Context ctx = ctxSup.get();
                    ctx.enqueueWork(() -> {
                        ServerPlayer sender = ctx.getSender();
                        if (sender != null) {
                            CommonNetBinding.dispatchServerRpc(sender, pkt.channel(), pkt.data());
                        }
                    });
                    ctx.setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
    }

    private static void handleClient(Supplier<NetworkEvent.Context> ctxSup, Runnable action) {
        NetworkEvent.Context ctx = ctxSup.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> action));
        ctx.setPacketHandled(true);
    }

    public static void sendSyncFullToPlayer(
            ServerPlayer player,
            Map<String, CompoundTag> globalEntries,
            Map<String, CompoundTag> playerEntries
    ) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncFullPacket(globalEntries, playerEntries));
    }

    public static void sendSyncDeltaToAll(
            MinecraftServer server,
            SyncScope scope,
            Map<String, CompoundTag> entries
    ) {
        if (entries.isEmpty() || server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        CHANNEL.send(PacketDistributor.ALL.noArg(), new SyncDeltaPacket(scope, entries));
    }

    public static void sendSyncDeltaToPlayer(
            ServerPlayer player,
            SyncScope scope,
            Map<String, CompoundTag> entries
    ) {
        if (entries.isEmpty()) {
            return;
        }
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncDeltaPacket(scope, entries));
    }

    public static void sendConfigSyncToPlayer(ServerPlayer player, Map<String, CompoundTag> configs) {
        if (configs.isEmpty()) {
            return;
        }
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ConfigSyncPacket(configs));
    }

    public static void sendConfigSyncToAll(MinecraftServer server, Map<String, CompoundTag> configs) {
        if (configs.isEmpty() || server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        CHANNEL.send(PacketDistributor.ALL.noArg(), new ConfigSyncPacket(configs));
    }

    public static void sendRpcToServer(String channel, CompoundTag data) {
        CHANNEL.sendToServer(new RpcC2SPacket(channel, data));
    }

    public static void sendRpcToPlayer(ServerPlayer player, String channel, CompoundTag data) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new RpcS2CPacket(channel, data));
    }

    public static void sendRpcToAll(MinecraftServer server, String channel, CompoundTag data) {
        if (server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        CHANNEL.send(PacketDistributor.ALL.noArg(), new RpcS2CPacket(channel, data));
    }

    public static void sendRpcToDimension(ServerLevel level, String channel, CompoundTag data) {
        CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), new RpcS2CPacket(channel, data));
    }

    public static void sendRpcToTracking(Entity entity, String channel, CompoundTag data) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> entity), new RpcS2CPacket(channel, data));
    }

    public static void sendReloadClientToAll(MinecraftServer server) {
        if (server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        CHANNEL.send(PacketDistributor.ALL.noArg(), ReloadClientPacket.INSTANCE);
    }
}
