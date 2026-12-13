package com.hp.commonjs.sync;

import com.hp.commonjs.CommonJS;
import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全服同步容器的世界持久化存档对象（26.1.2 NeoForge）：
 * 基于 26.1 SavedDataType + Codec 存储所有声明了 { persist: true } 的 GLOBAL 同步键。
 */
public final class CommonSyncSavedData extends SavedData {
    public static final Identifier DATA_ID = Identifier.fromNamespaceAndPath(CommonJS.MOD_ID, "sync_data");

    private static final Codec<CommonSyncSavedData> CODEC = Codec.unboundedMap(Codec.STRING, CompoundTag.CODEC)
            .optionalFieldOf("entries", Collections.emptyMap())
            .codec()
            .xmap(CommonSyncSavedData::fromMap, CommonSyncSavedData::copyEntriesMap);

    public static final SavedDataType<CommonSyncSavedData> TYPE =
            new SavedDataType<>(DATA_ID, CommonSyncSavedData::new, CODEC);

    private final Map<String, CompoundTag> entries = new LinkedHashMap<>();

    public CommonSyncSavedData() {
    }

    private static CommonSyncSavedData fromMap(Map<String, CompoundTag> loaded) {
        CommonSyncSavedData data = new CommonSyncSavedData();
        for (Map.Entry<String, CompoundTag> entry : loaded.entrySet()) {
            data.entries.put(entry.getKey(), entry.getValue().copy());
        }
        return data;
    }

    private Map<String, CompoundTag> copyEntriesMap() {
        Map<String, CompoundTag> out = new LinkedHashMap<>(entries.size());
        for (Map.Entry<String, CompoundTag> entry : entries.entrySet()) {
            out.put(entry.getKey(), entry.getValue().copy());
        }
        return out;
    }

    public static CommonSyncSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public Map<String, CompoundTag> getEntriesView() {
        return Collections.unmodifiableMap(entries);
    }

    public CompoundTag getEntry(String key) {
        return entries.get(key);
    }

    public void putEntry(String key, CompoundTag encodedValue) {
        entries.put(key, encodedValue.copy());
        setDirty();
    }

    public void removeEntry(String key) {
        if (entries.remove(key) != null) {
            setDirty();
        }
    }
}
