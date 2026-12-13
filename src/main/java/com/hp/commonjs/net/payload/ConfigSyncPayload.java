package com.hp.commonjs.net.payload;

import com.hp.commonjs.CommonJS;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;

/**
 * 服务端 -> 客户端共享配置同步载荷：将服务端 config/commonjs/*.json 权威配置同步至客户端镜像。
 */
public record ConfigSyncPayload(
        Map<String, CompoundTag> configs
) implements CustomPacketPayload {
    public static final Type<ConfigSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CommonJS.MOD_ID, "config_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ConfigSyncPayload> STREAM_CODEC =
            StreamCodec.of(ConfigSyncPayload::encode, ConfigSyncPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, ConfigSyncPayload payload) {
        SyncFullPayload.writeTagMap(buf, payload.configs);
    }

    private static ConfigSyncPayload decode(RegistryFriendlyByteBuf buf) {
        return new ConfigSyncPayload(SyncFullPayload.readTagMap(buf));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
