package com.hp.commonjs.net.payload;

import com.hp.commonjs.CommonJS;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 -> 客户端脚本重载通知载荷：配合 /commonjs reload 联动刷新客户端 common_scripts 与 client_scripts。
 */
public record ReloadClientPayload() implements CustomPacketPayload {
    public static final ReloadClientPayload INSTANCE = new ReloadClientPayload();

    public static final Type<ReloadClientPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CommonJS.MOD_ID, "reload_client"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ReloadClientPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
