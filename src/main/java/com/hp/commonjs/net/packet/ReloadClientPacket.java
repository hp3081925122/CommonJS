package com.hp.commonjs.net.packet;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端通知客户端触发客户端脚本（含 common_scripts 客户端部分）重载的指令数据包。
 */
public final class ReloadClientPacket {
    public static final ReloadClientPacket INSTANCE = new ReloadClientPacket();

    private ReloadClientPacket() {
    }

    public static void encode(ReloadClientPacket pkt, FriendlyByteBuf buf) {
    }

    public static ReloadClientPacket decode(FriendlyByteBuf buf) {
        return INSTANCE;
    }
}
