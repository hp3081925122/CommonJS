package com.hp.commonjs.net.packet;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

import java.util.Map;

/**
 * 服务端 -> 客户端共享配置（CommonConfig）同步数据包。
 */
public record ConfigSyncPacket(Map<String, CompoundTag> configs) {
    public static void encode(ConfigSyncPacket pkt, FriendlyByteBuf buf) {
        SyncFullPacket.writeTagMap(buf, pkt.configs);
    }

    public static ConfigSyncPacket decode(FriendlyByteBuf buf) {
        return new ConfigSyncPacket(SyncFullPacket.readTagMap(buf));
    }
}
