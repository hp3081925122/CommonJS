package com.hp.commonjs.net.payload;

import com.hp.commonjs.CommonJS;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 -> 服务端轻量 RPC 通信载荷。
 */
public record RpcC2SPayload(
        String channel,
        CompoundTag data
) implements CustomPacketPayload {
    public static final Type<RpcC2SPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CommonJS.MOD_ID, "rpc_c2s"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RpcC2SPayload> STREAM_CODEC =
            StreamCodec.of(RpcC2SPayload::encode, RpcC2SPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, RpcC2SPayload payload) {
        buf.writeUtf(payload.channel);
        buf.writeNbt(payload.data);
    }

    private static RpcC2SPayload decode(RegistryFriendlyByteBuf buf) {
        String channel = buf.readUtf();
        CompoundTag nbt = buf.readNbt();
        return new RpcC2SPayload(channel, nbt == null ? new CompoundTag() : nbt);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
