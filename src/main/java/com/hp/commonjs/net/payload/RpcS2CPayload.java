package com.hp.commonjs.net.payload;

import com.hp.commonjs.CommonJS;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 -> 客户端轻量 RPC 通信载荷。
 */
public record RpcS2CPayload(
        String channel,
        CompoundTag data
) implements CustomPacketPayload {
    public static final Type<RpcS2CPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CommonJS.MOD_ID, "rpc_s2c"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RpcS2CPayload> STREAM_CODEC =
            StreamCodec.of(RpcS2CPayload::encode, RpcS2CPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, RpcS2CPayload payload) {
        buf.writeUtf(payload.channel);
        buf.writeNbt(payload.data);
    }

    private static RpcS2CPayload decode(RegistryFriendlyByteBuf buf) {
        String channel = buf.readUtf();
        CompoundTag nbt = buf.readNbt();
        return new RpcS2CPayload(channel, nbt == null ? new CompoundTag() : nbt);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
