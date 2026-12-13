package com.hp.commonjs.net.packet;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.FriendlyByteBuf;

/**
 * 客户端 -> 服务端轻量 RPC 数据包（CommonNet.channel().sendToServer）。
 */
public record RpcC2SPacket(String channel, CompoundTag data) {
    private static final long MAX_NBT_BYTES = 2L * 1024L * 1024L;

    public static void encode(RpcC2SPacket pkt, FriendlyByteBuf buf) {
        buf.writeUtf(pkt.channel, 128);
        buf.writeNbt(pkt.data);
    }

    public static RpcC2SPacket decode(FriendlyByteBuf buf) {
        String channel = buf.readUtf(128);
        CompoundTag tag = buf.readNbt(new NbtAccounter(MAX_NBT_BYTES));
        return new RpcC2SPacket(channel, tag != null ? tag : new CompoundTag());
    }
}
