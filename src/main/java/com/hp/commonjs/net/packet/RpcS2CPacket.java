package com.hp.commonjs.net.packet;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端 -> 客户端轻量 RPC 数据包（CommonNet.channel().sendTo / sendToAll / sendToDimension / sendToTracking）。
 */
public record RpcS2CPacket(String channel, CompoundTag data) {
    private static final long MAX_NBT_BYTES = 4L * 1024L * 1024L;

    public static void encode(RpcS2CPacket pkt, FriendlyByteBuf buf) {
        buf.writeUtf(pkt.channel, 128);
        buf.writeNbt(pkt.data);
    }

    public static RpcS2CPacket decode(FriendlyByteBuf buf) {
        String channel = buf.readUtf(128);
        CompoundTag tag = buf.readNbt(new NbtAccounter(MAX_NBT_BYTES));
        return new RpcS2CPacket(channel, tag != null ? tag : new CompoundTag());
    }
}
