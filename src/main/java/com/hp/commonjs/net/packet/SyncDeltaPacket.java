package com.hp.commonjs.net.packet;

import com.hp.commonjs.sync.SyncScope;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

import java.util.Map;

/**
 * 服务端 -> 客户端增量同步数据包（同 tick 脏键合并批处理下发）。
 */
public record SyncDeltaPacket(
        SyncScope scope,
        Map<String, CompoundTag> entries
) {
    public static void encode(SyncDeltaPacket pkt, FriendlyByteBuf buf) {
        buf.writeEnum(pkt.scope);
        SyncFullPacket.writeTagMap(buf, pkt.entries);
    }

    public static SyncDeltaPacket decode(FriendlyByteBuf buf) {
        SyncScope scope = buf.readEnum(SyncScope.class);
        Map<String, CompoundTag> entries = SyncFullPacket.readTagMap(buf);
        return new SyncDeltaPacket(scope, entries);
    }
}
