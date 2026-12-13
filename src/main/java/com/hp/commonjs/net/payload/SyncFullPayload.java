package com.hp.commonjs.net.payload;

import com.hp.commonjs.CommonJS;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 服务端 -> 客户端全量同步载荷：在玩家登录、重生或服务端脚本重载后下发全服与该玩家专属快照。
 */
public record SyncFullPayload(
        Map<String, CompoundTag> globalEntries,
        Map<String, CompoundTag> playerEntries
) implements CustomPacketPayload {
    public static final Type<SyncFullPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CommonJS.MOD_ID, "sync_full"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SyncFullPayload> STREAM_CODEC =
            StreamCodec.of(SyncFullPayload::encode, SyncFullPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, SyncFullPayload payload) {
        writeTagMap(buf, payload.globalEntries);
        writeTagMap(buf, payload.playerEntries);
    }

    private static SyncFullPayload decode(RegistryFriendlyByteBuf buf) {
        return new SyncFullPayload(readTagMap(buf), readTagMap(buf));
    }

    public static void writeTagMap(RegistryFriendlyByteBuf buf, Map<String, CompoundTag> map) {
        buf.writeVarInt(map.size());
        for (Map.Entry<String, CompoundTag> entry : map.entrySet()) {
            buf.writeUtf(entry.getKey());
            buf.writeNbt(entry.getValue());
        }
    }

    public static Map<String, CompoundTag> readTagMap(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        Map<String, CompoundTag> map = new LinkedHashMap<>(Math.max(0, count));
        for (int i = 0; i < count; i++) {
            String key = buf.readUtf();
            CompoundTag nbt = buf.readNbt();
            map.put(key, nbt == null ? new CompoundTag() : nbt);
        }
        return map;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
