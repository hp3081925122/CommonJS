package com.hp.commonjs.net.packet;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.FriendlyByteBuf;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 服务端 -> 客户端全量同步快照数据包（玩家进服、重生或 /reload 时下发）。
 */
public record SyncFullPacket(
        Map<String, CompoundTag> globalEntries,
        Map<String, CompoundTag> playerEntries
) {
    private static final long MAX_NBT_BYTES = 8L * 1024L * 1024L;

    public static void encode(SyncFullPacket pkt, FriendlyByteBuf buf) {
        writeTagMap(buf, pkt.globalEntries);
        writeTagMap(buf, pkt.playerEntries);
    }

    public static SyncFullPacket decode(FriendlyByteBuf buf) {
        return new SyncFullPacket(readTagMap(buf), readTagMap(buf));
    }

    static void writeTagMap(FriendlyByteBuf buf, Map<String, CompoundTag> map) {
        buf.writeVarInt(map.size());
        for (Map.Entry<String, CompoundTag> entry : map.entrySet()) {
            buf.writeUtf(entry.getKey(), 256);
            buf.writeNbt(entry.getValue());
        }
    }

    static Map<String, CompoundTag> readTagMap(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        Map<String, CompoundTag> out = new LinkedHashMap<>(size);
        for (int i = 0; i < size; i++) {
            String key = buf.readUtf(256);
            CompoundTag tag = buf.readNbt(new NbtAccounter(MAX_NBT_BYTES));
            out.put(key, tag != null ? tag : new CompoundTag());
        }
        return out;
    }
}
