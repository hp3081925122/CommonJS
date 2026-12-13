package com.hp.commonjs.sync;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全服同步容器的世界持久化存档对象：存储所有声明了 { persist: true } 的 GLOBAL 同步键。
 */
public final class CommonSyncSavedData extends SavedData {
    public static final String DATA_NAME = "commonjs_sync_data";

    private final Map<String, CompoundTag> entries = new LinkedHashMap<>();

    public static SavedData.Factory<CommonSyncSavedData> factory() {
        return new SavedData.Factory<>(CommonSyncSavedData::new, CommonSyncSavedData::load);
    }

    public static CommonSyncSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    private static CommonSyncSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        CommonSyncSavedData data = new CommonSyncSavedData();
        CompoundTag root = tag.getCompound("entries");
        for (String key : root.getAllKeys()) {
            data.entries.put(key, root.getCompound(key).copy());
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        for (Map.Entry<String, CompoundTag> entry : entries.entrySet()) {
            root.put(entry.getKey(), entry.getValue().copy());
        }
        tag.put("entries", root);
        return tag;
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
