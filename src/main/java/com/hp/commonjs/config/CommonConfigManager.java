package com.hp.commonjs.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.hp.commonjs.CommonJS;
import com.hp.commonjs.CommonJSPaths;
import com.hp.commonjs.kubejs.CommonReloadCoordinator;
import com.hp.commonjs.net.CommonJSNetwork;
import com.hp.commonjs.sync.SyncContainerStore;
import com.hp.commonjs.sync.SyncValueCodec;
import dev.latvian.mods.kubejs.script.KubeJSContext;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.Callable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 服务端同步到客户端的共享配置管理器（CommonConfig）：
 * 自动在 config/commonjs/<name>.json 生成/补全 JSON 配置，并在玩家登录与重载时向客户端下发权威配置镜像。
 */
public final class CommonConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record ConfigDef(String name, Path filePath, Map<String, Object> defaults) {
    }

    private record ConfigListener(ScriptType side, String name, Callable callback) {
    }

    private static final Map<String, ConfigDef> DEFINITIONS = new ConcurrentHashMap<>();
    private static final Map<String, Map<String, Object>> SERVER_VALUES = new ConcurrentHashMap<>();
    private static final Map<String, Map<String, Object>> CLIENT_VALUES = new ConcurrentHashMap<>();
    private static final CopyOnWriteArrayList<ConfigListener> LISTENERS = new CopyOnWriteArrayList<>();

    private CommonConfigManager() {
    }

    /**
     * 定义或刷新一份共享配置：在 startup/server 端从磁盘读取并补全缺省字段；在 client 端初始化本地兜底值。
     */
    @SuppressWarnings("unchecked")
    public static ConfigDef define(ScriptType side, String name, Map<String, Object> defaultsCanonical) {
        Path file = CommonJSPaths.resolveConfigFile(name);
        Map<String, Object> safeDefaults = (Map<String, Object>) SyncValueCodec.deepCopy(defaultsCanonical);
        ConfigDef def = new ConfigDef(name.trim(), file, safeDefaults);
        DEFINITIONS.put(def.name(), def);

        if (side == ScriptType.SERVER || side == ScriptType.STARTUP) {
            Map<String, Object> loaded = loadAndSaveConfigFile(def);
            SERVER_VALUES.put(def.name(), loaded);
        } else if (side == ScriptType.CLIENT) {
            // 客户端若还未收到服务端下发，先加载本地默认值兜底（不覆盖已收到的服务端配置）
            CLIENT_VALUES.putIfAbsent(def.name(), loadLocalFallback(def));
        }
        return def;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> getValues(ScriptType side, String name) {
        if (side == ScriptType.CLIENT) {
            Map<String, Object> clientMap = CLIENT_VALUES.get(name);
            if (clientMap != null) {
                return clientMap;
            }
        }
        Map<String, Object> serverMap = SERVER_VALUES.get(name);
        if (serverMap != null) {
            return serverMap;
        }
        ConfigDef def = DEFINITIONS.get(name);
        return def == null ? Collections.emptyMap() : (Map<String, Object>) SyncValueCodec.deepCopy(def.defaults());
    }

    public static @Nullable ConfigDef getDefinition(String name) {
        return DEFINITIONS.get(name);
    }

    public static Map<String, ConfigDef> getDefinitionsView() {
        return Collections.unmodifiableMap(DEFINITIONS);
    }

    public static Runnable addListener(ScriptType side, String name, Callable callback) {
        if (callback == null) {
            return () -> {
            };
        }
        ConfigListener entry = new ConfigListener(side, name, callback);
        LISTENERS.add(entry);
        return () -> LISTENERS.remove(entry);
    }

    public static void clearListenersForSide(ScriptType side) {
        LISTENERS.removeIf(l -> l.side() == side);
    }

    /**
     * 重新从磁盘加载单个配置并同步到所有在线客户端。
     */
    public static void reloadOne(String name) {
        ConfigDef def = DEFINITIONS.get(name);
        if (def == null) {
            return;
        }
        Map<String, Object> loaded = loadAndSaveConfigFile(def);
        SERVER_VALUES.put(name, loaded);
        fireListeners(ScriptType.SERVER, name, loaded);

        MinecraftServer server = SyncContainerStore.getActiveServer();
        if (server != null) {
            Map<String, CompoundTag> payload = new LinkedHashMap<>();
            payload.put(name, SyncValueCodec.toNbt(loaded, server.registryAccess()));
            CommonJSNetwork.sendConfigSyncToAll(server, payload);
        }
    }

    /**
     * 重新从磁盘加载全部已定义配置并同步到所有在线客户端。
     */
    public static void reloadAllAndSync(@Nullable MinecraftServer server) {
        for (ConfigDef def : DEFINITIONS.values()) {
            Map<String, Object> loaded = loadAndSaveConfigFile(def);
            SERVER_VALUES.put(def.name(), loaded);
            fireListeners(ScriptType.SERVER, def.name(), loaded);
        }
        if (server != null) {
            CommonJSNetwork.sendConfigSyncToAll(server, encodeAllServerConfigs(server.registryAccess()));
        }
    }

    public static void onServerScriptsReloaded() {
        MinecraftServer server = SyncContainerStore.getActiveServer();
        if (server != null) {
            CommonJSNetwork.sendConfigSyncToAll(server, encodeAllServerConfigs(server.registryAccess()));
        }
    }

    public static void onPlayerLoggedIn(ServerPlayer player) {
        Map<String, CompoundTag> encoded = encodeAllServerConfigs(player.registryAccess());
        CommonJSNetwork.sendConfigSyncToPlayer(player, encoded);
    }

    public static void onClientLoggedOut() {
        CLIENT_VALUES.clear();
        // 恢复已声明配置的本地默认值兜底
        for (ConfigDef def : DEFINITIONS.values()) {
            CLIENT_VALUES.put(def.name(), loadLocalFallback(def));
        }
    }

    @SuppressWarnings("unchecked")
    public static void applyClientSync(Map<String, CompoundTag> configs, @Nullable HolderLookup.Provider registries) {
        for (Map.Entry<String, CompoundTag> entry : configs.entrySet()) {
            Object decoded = SyncValueCodec.fromNbt(entry.getValue(), registries);
            if (decoded instanceof Map<?, ?> map) {
                Map<String, Object> typed = (Map<String, Object>) map;
                CLIENT_VALUES.put(entry.getKey(), typed);
                fireListeners(ScriptType.CLIENT, entry.getKey(), typed);
            }
        }
    }

    private static Map<String, CompoundTag> encodeAllServerConfigs(HolderLookup.Provider registries) {
        Map<String, CompoundTag> out = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Object>> entry : SERVER_VALUES.entrySet()) {
            out.put(entry.getKey(), SyncValueCodec.toNbt(entry.getValue(), registries));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> loadLocalFallback(ConfigDef def) {
        if (Files.exists(def.filePath())) {
            return loadAndSaveConfigFile(def);
        }
        return (Map<String, Object>) SyncValueCodec.deepCopy(def.defaults());
    }

    /**
     * 读取磁盘 JSON 配置，自动补齐缺失的默认键并在必要时写回磁盘。
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> loadAndSaveConfigFile(ConfigDef def) {
        CommonJSPaths.ensureDirectories();
        Path file = def.filePath();
        Map<String, Object> merged = new LinkedHashMap<>();
        boolean needWrite = false;

        if (Files.exists(file)) {
            try {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                JsonElement root = JsonParser.parseString(text);
                if (root.isJsonObject()) {
                    Object parsed = fromJson(root);
                    if (parsed instanceof Map<?, ?> map) {
                        for (Map.Entry<?, ?> entry : map.entrySet()) {
                            merged.put(String.valueOf(entry.getKey()), entry.getValue());
                        }
                    }
                } else {
                    needWrite = true;
                }
            } catch (Exception ex) {
                CommonJS.LOGGER.error("[CommonJS] Failed to parse config file {}, falling back to defaults", file, ex);
                needWrite = true;
            }
        } else {
            needWrite = true;
        }

        if (mergeMissingDefaults(merged, def.defaults())) {
            needWrite = true;
        }

        if (needWrite) {
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(toJson(merged)) + "\n", StandardCharsets.UTF_8);
            } catch (IOException ex) {
                CommonJS.LOGGER.error("[CommonJS] Failed to write config file {}", file, ex);
            }
        }
        return merged;
    }

    @SuppressWarnings("unchecked")
    private static boolean mergeMissingDefaults(Map<String, Object> target, Map<String, Object> defaults) {
        boolean changed = false;
        for (Map.Entry<String, Object> entry : defaults.entrySet()) {
            String key = entry.getKey();
            Object defVal = entry.getValue();
            if (!target.containsKey(key)) {
                target.put(key, SyncValueCodec.deepCopy(defVal));
                changed = true;
            } else if (target.get(key) instanceof Map<?, ?> existingSub && defVal instanceof Map<?, ?> defSub) {
                if (mergeMissingDefaults((Map<String, Object>) existingSub, (Map<String, Object>) defSub)) {
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static JsonElement toJson(@Nullable Object canonical) {
        if (canonical == null) {
            return com.google.gson.JsonNull.INSTANCE;
        }
        if (canonical instanceof Boolean b) {
            return new JsonPrimitive(b);
        }
        if (canonical instanceof Number n) {
            return new JsonPrimitive(n);
        }
        if (canonical instanceof String s) {
            return new JsonPrimitive(s);
        }
        if (canonical instanceof List<?> list) {
            JsonArray arr = new JsonArray();
            for (Object item : list) {
                arr.add(toJson(item));
            }
            return arr;
        }
        if (canonical instanceof Map<?, ?> map) {
            JsonObject obj = new JsonObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                obj.add(String.valueOf(entry.getKey()), toJson(entry.getValue()));
            }
            return obj;
        }
        return new JsonPrimitive(String.valueOf(canonical));
    }

    private static @Nullable Object fromJson(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive prim = element.getAsJsonPrimitive();
            if (prim.isBoolean()) {
                return prim.getAsBoolean();
            }
            if (prim.isString()) {
                return prim.getAsString();
            }
            if (prim.isNumber()) {
                double d = prim.getAsDouble();
                if (Math.floor(d) == d && d >= Long.MIN_VALUE && d <= Long.MAX_VALUE) {
                    return prim.getAsLong();
                }
                return d;
            }
        }
        if (element.isJsonArray()) {
            JsonArray arr = element.getAsJsonArray();
            List<Object> list = new ArrayList<>(arr.size());
            for (JsonElement item : arr) {
                list.add(fromJson(item));
            }
            return list;
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                map.put(entry.getKey(), fromJson(entry.getValue()));
            }
            return map;
        }
        return null;
    }

    private static void fireListeners(ScriptType side, String name, Map<String, Object> values) {
        if (LISTENERS.isEmpty()) {
            return;
        }
        List<ConfigListener> matched = null;
        for (ConfigListener listener : LISTENERS) {
            if (listener.side() == side && listener.name().equals(name)) {
                if (matched == null) {
                    matched = new ArrayList<>();
                }
                matched.add(listener);
            }
        }
        if (matched == null || matched.isEmpty()) {
            return;
        }
        ScriptManager manager = CommonReloadCoordinator.getScriptManager(side);
        if (manager == null || manager.contextFactory == null) {
            return;
        }
        KubeJSContext cx = (KubeJSContext) manager.contextFactory.enter();
        Object jsSnapshot = SyncValueCodec.toPlainJs(cx, cx.topLevelScope, values);
        for (ConfigListener listener : matched) {
            try {
                listener.callback().call(cx, cx.topLevelScope, cx.topLevelScope, new Object[]{jsSnapshot, name});
            } catch (Throwable ex) {
                side.console.error("[CommonJS] CommonConfig $onChange 回调执行失败 (config=" + name + ")", ex);
            }
        }
    }
}
