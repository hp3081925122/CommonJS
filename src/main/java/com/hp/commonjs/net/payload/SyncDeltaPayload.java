package com.hp.commonjs.net.payload;

import com.hp.commonjs.CommonJS;
import com.hp.commonjs.sync.SyncScope;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;

/**
 * 服务端 -> 客户端增量同步载荷：每 tick 合并发送本 tick 内变更的同步键。
 */
public record SyncDeltaPayload(
        SyncScope scope,
        Map<String, CompoundTag> entries
) implements CustomPacketPayload {
    public static final Type<SyncDeltaPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CommonJS.MOD_ID, "sync_delta"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SyncDeltaPayload> STREAM_CODEC =
            StreamCodec.of(SyncDeltaPayload::encode, SyncDeltaPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, SyncDeltaPayload payload) {
        buf.writeBoolean(payload.scope == SyncScope.PLAYER);
        SyncFullPayload.writeTagMap(buf, payload.entries);
    }

    private static SyncDeltaPayload decode(RegistryFriendlyByteBuf buf) {
        SyncScope scope = buf.readBoolean() ? SyncScope.PLAYER : SyncScope.GLOBAL;
        return new SyncDeltaPayload(scope, SyncFullPayload.readTagMap(buf));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
