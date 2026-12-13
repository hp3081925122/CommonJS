package com.hp.commonjs.sync;

import com.hp.commonjs.CommonJS;
import com.hp.commonjs.kubejs.CommonReloadCoordinator;
import com.hp.commonjs.net.CommonJSNetwork;
import dev.latvian.mods.kubejs.script.KubeJSContext;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.Callable;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * CommonSync 核心状态仓库：
 * 严格隔离服务端权威数据与客户端网络镜像（即使在单人同 JVM 下也绝不共享可变引用），
 * 负责同 tick 变更批处理同步、玩家登录/重生/退出生命周期以及世界/玩家 NBT 持久化。
 */
public final class SyncContainerStore {
    public static final String PLAYER_NBT_KEY = "commonjs_sync";

    public record ContainerDef(
            String key,
            SyncScope scope,
            SyncKind kind,
            Object defaultValue,
            SyncOptions options
    ) {
    }

    private record ListenerEntry(
            ScriptType side,
            SyncScope scope,
            String key,
            @Nullable UUID playerId,
            Callable callback
    ) {
    }

    // 容器定义（按 scope:key 索引）
    private static final Map<String, ContainerDef> DEFINITIONS = new ConcurrentHashMap<>();

    // 服务端权威存储
    private static final Map<String, Object> SERVER_GLOBAL = new ConcurrentHashMap<>();
    private static final Map<UUID, Map<String, Object>> SERVER_PLAYER = new ConcurrentHashMap<>();

    // 服务端待同步脏键（tick 末合并发包）
    private static final Set<String> DIRTY_GLOBAL = Collections.synchronizedSet(new LinkedHashSet<>());
    private static final Map<UUID, Set<String>> DIRTY_PLAYER = new ConcurrentHashMap<>();

    // 客户端网络镜像存储（仅通过 S2C Payload 更新）
    private static final Map<String, Object> CLIENT_GLOBAL = new ConcurrentHashMap<>();
    private static final Map<String, Object> CLIENT_PLAYER = new ConcurrentHashMap<>();

    // 响应式变更监听器
    private static final CopyOnWriteArrayList<ListenerEntry> LISTENERS = new CopyOnWriteArrayList<>();

    private static volatile @Nullable MinecraftServer activeServer;

    private SyncContainerStore() {
    }

    private static String defId(SyncScope scope, String key) {
        return scope.name() + ":" + key;
    }

    public static void validateKey(@Nullable Context cx, String key) {
        if (key == null || key.isBlank()) {
            throw SyncValueCodec.typeError(cx, "同步容器 key 不能为空");
        }
        if (key.length() > 128) {
            throw SyncValueCodec.typeError(cx, "同步容器 key 长度不能超过 128: " + key);
        }
    }

    public static void validateKey(String key) {
        validateKey(null, key);
    }

    /**
     * 注册同步容器定义；按当前脚本端初始化对应存储视图。
     */
    public static ContainerDef registerDefinition(
            ScriptType side,
            String key,
            SyncScope scope,
            SyncKind kind,
            Object defaultCanonical,
            SyncOptions options
    ) {
        validateKey(key);
        Object safeDefault = ensureKind(kind, SyncValueCodec.deepCopy(defaultCanonical));
        ContainerDef def = new ContainerDef(key, scope, kind, safeDefault, options);
        DEFINITIONS.put(defId(scope, key), def);

        if (side == ScriptType.SERVER) {
            if (scope == SyncScope.GLOBAL) {
                initServerGlobalValue(def);
            } else {
                // 非持久化且不保留的按玩家键在重载时先清理历史离线缓存，避免旧值残留
                if (!def.options().persist() && !def.options().keepOnReload()) {
                    for (Map<String, Object> pMap : SERVER_PLAYER.values()) {
                        pMap.remove(def.key());
                    }
                }
                // 若已有在线玩家（例如运行时 /reload），立即为在线玩家补齐该键
                MinecraftServer server = activeServer;
                if (server != null) {
                    for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                        initServerPlayerValue(player, def);
                    }
                }
            }
        } else if (side == ScriptType.CLIENT) {
            // 客户端若尚未收到服务端下发的值，先用默认值兜底，绝不覆盖已同步的值
            if (scope == SyncScope.GLOBAL) {
                CLIENT_GLOBAL.putIfAbsent(key, SyncValueCodec.deepCopy(safeDefault));
            } else {
                CLIENT_PLAYER.putIfAbsent(key, SyncValueCodec.deepCopy(safeDefault));
            }
        }
        return def;
    }

    @SuppressWarnings("unchecked")
    private static Object ensureKind(SyncKind kind, @Nullable Object value) {
        return switch (kind) {
            case ARRAY -> value instanceof List<?> ? value : new ArrayList<>();
            case OBJECT -> value instanceof Map<?, ?> ? value : new LinkedHashMap<String, Object>();
            case VALUE -> value;
        };
    }

    private static void initServerGlobalValue(ContainerDef def) {
        if (def.options().persist()) {
            MinecraftServer server = activeServer;
            if (server != null) {
                CommonSyncSavedData saved = CommonSyncSavedData.get(server);
                CompoundTag existingTag = saved.getEntry(def.key());
                if (existingTag != null) {
                    Object decoded = SyncValueCodec.fromNbt(existingTag, server.registryAccess());
                    Object merged = mergeDefaults(def.kind(), decoded, def.defaultValue());
                    SERVER_GLOBAL.put(def.key(), merged);
                    return;
                }
            }
            SERVER_GLOBAL.putIfAbsent(def.key(), SyncValueCodec.deepCopy(def.defaultValue()));
            return;
        }
        if (def.options().keepOnReload() && SERVER_GLOBAL.containsKey(def.key())) {
            return;
        }
        SERVER_GLOBAL.put(def.key(), SyncValueCodec.deepCopy(def.defaultValue()));
        DIRTY_GLOBAL.add(def.key());
    }

    private static void initServerPlayerValue(ServerPlayer player, ContainerDef def) {
        Map<String, Object> playerMap = SERVER_PLAYER.computeIfAbsent(player.getUUID(), id -> new ConcurrentHashMap<>());
        if (def.options().persist()) {
            CompoundTag syncRoot = player.getPersistentData().getCompoundOrEmpty(PLAYER_NBT_KEY);
            if (syncRoot.contains(def.key())) {
                Object decoded = SyncValueCodec.fromNbt(syncRoot.getCompoundOrEmpty(def.key()), player.registryAccess());
                playerMap.put(def.key(), mergeDefaults(def.kind(), decoded, def.defaultValue()));
                return;
            }
            playerMap.putIfAbsent(def.key(), SyncValueCodec.deepCopy(def.defaultValue()));
            return;
        }
        if (playerMap.containsKey(def.key())) {
            return;
        }
        playerMap.put(def.key(), SyncValueCodec.deepCopy(def.defaultValue()));
        markPlayerDirty(player.getUUID(), def.key());
    }

    /**
     * 对于持久化的 OBJECT 类型，若脚本后续新增了默认字段，自动补齐缺失键而不覆盖已有存档值。
     */
    @SuppressWarnings("unchecked")
    private static Object mergeDefaults(SyncKind kind, @Nullable Object loaded, @Nullable Object defaultVal) {
        if (kind == SyncKind.OBJECT && loaded instanceof Map<?, ?> loadedMap && defaultVal instanceof Map<?, ?> defMap) {
            LinkedHashMap<String, Object> merged = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : loadedMap.entrySet()) {
                merged.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            for (Map.Entry<?, ?> entry : defMap.entrySet()) {
                String k = String.valueOf(entry.getKey());
                if (!merged.containsKey(k)) {
                    merged.put(k, SyncValueCodec.deepCopy(entry.getValue()));
                }
            }
            return merged;
        }
        return loaded == null ? SyncValueCodec.deepCopy(defaultVal) : ensureKind(kind, loaded);
    }

    /**
     * 读取指定端与作用域的当前规范值。
     */
    public static @Nullable Object getValue(ScriptType side, SyncScope scope, String key, @Nullable UUID playerId) {
        if (side == ScriptType.STARTUP) {
            ContainerDef def = DEFINITIONS.get(defId(scope, key));
            return def == null ? null : SyncValueCodec.deepCopy(def.defaultValue());
        }
        if (side == ScriptType.CLIENT) {
            Object val = scope == SyncScope.GLOBAL ? CLIENT_GLOBAL.get(key) : CLIENT_PLAYER.get(key);
            if (val == null) {
                ContainerDef def = DEFINITIONS.get(defId(scope, key));
                if (def != null) {
                    val = SyncValueCodec.deepCopy(def.defaultValue());
                    if (scope == SyncScope.GLOBAL) {
                        CLIENT_GLOBAL.put(key, val);
                    } else {
                        CLIENT_PLAYER.put(key, val);
                    }
                }
            }
            return val;
        }
        // SERVER 端
        if (scope == SyncScope.GLOBAL) {
            Object val = SERVER_GLOBAL.get(key);
            if (val == null) {
                ContainerDef def = DEFINITIONS.get(defId(scope, key));
                if (def != null) {
                    val = SyncValueCodec.deepCopy(def.defaultValue());
                    SERVER_GLOBAL.put(key, val);
                }
            }
            return val;
        }
        if (playerId == null) {
            throw new IllegalStateException("服务端读取按玩家同步容器必须指定玩家: " + key);
        }
        Map<String, Object> pMap = SERVER_PLAYER.computeIfAbsent(playerId, id -> new ConcurrentHashMap<>());
        Object val = pMap.get(key);
        if (val == null) {
            ContainerDef def = DEFINITIONS.get(defId(scope, key));
            if (def != null) {
                val = SyncValueCodec.deepCopy(def.defaultValue());
                pMap.put(key, val);
            }
        }
        return val;
    }

    /**
     * 仅允许在 SERVER 端替换整个容器值并标记同步。
     */
    public static void setValue(@Nullable Context cx, ScriptType side, SyncScope scope, String key, @Nullable UUID playerId, @Nullable Object canonicalValue) {
        ensureWritable(cx, side, key);
        if (scope == SyncScope.GLOBAL) {
            if (canonicalValue == null) {
                SERVER_GLOBAL.remove(key);
            } else {
                SERVER_GLOBAL.put(key, canonicalValue);
            }
            markDirty(side, scope, key, null);
        } else {
            if (playerId == null) {
                throw SyncValueCodec.typeError(cx, "服务端写入按玩家同步容器必须指定玩家: " + key);
            }
            Map<String, Object> pMap = SERVER_PLAYER.computeIfAbsent(playerId, id -> new ConcurrentHashMap<>());
            if (canonicalValue == null) {
                pMap.remove(key);
            } else {
                pMap.put(key, canonicalValue);
            }
            markDirty(side, scope, key, playerId);
        }
    }

    /**
     * 校验写入端权限：客户端镜像与 startup 期均禁止写入；在 Rhino 上下文中抛出原生可捕获的 JS TypeError。
     */
    public static void ensureWritable(@Nullable Context cx, ScriptType side, String key) {
        if (side == ScriptType.CLIENT) {
            String msg = "同步容器 '" + key + "' 在客户端为只读镜像，仅允许在服务端修改";
            if (cx != null) {
                throw ScriptRuntime.typeError(cx, msg);
            }
            throw new UnsupportedOperationException(msg);
        }
        if (side == ScriptType.STARTUP) {
            String msg = "同步容器 '" + key + "' 在 startup 阶段仅允许声明默认值，请在服务端修改";
            if (cx != null) {
                throw ScriptRuntime.typeError(cx, msg);
            }
            throw new UnsupportedOperationException(msg);
        }
    }

    public static void ensureWritable(ScriptType side, String key) {
        ensureWritable(null, side, key);
    }

    /**
     * 标记某同步键发生原地修改，安排在当前服务端 tick 结束时批处理下发并触发服务端本地监听。
     */
    public static void markDirty(ScriptType side, SyncScope scope, String key, @Nullable UUID playerId) {
        ensureWritable(side, key);
        if (scope == SyncScope.GLOBAL) {
            DIRTY_GLOBAL.add(key);
            fireListeners(ScriptType.SERVER, SyncScope.GLOBAL, key, null, SERVER_GLOBAL.get(key));
        } else if (playerId != null) {
            markPlayerDirty(playerId, key);
            Map<String, Object> pMap = SERVER_PLAYER.get(playerId);
            fireListeners(ScriptType.SERVER, SyncScope.PLAYER, key, playerId, pMap == null ? null : pMap.get(key));
        }
    }

    private static void markPlayerDirty(UUID playerId, String key) {
        DIRTY_PLAYER.computeIfAbsent(playerId, id -> Collections.synchronizedSet(new LinkedHashSet<>())).add(key);
    }

    /**
     * 注册响应式变更监听器，返回取消注册句柄。
     */
    public static Runnable addListener(ScriptType side, SyncScope scope, String key, @Nullable UUID playerId, Callable callback) {
        if (callback == null) {
            return () -> {
            };
        }
        ListenerEntry entry = new ListenerEntry(side, scope, key, playerId, callback);
        LISTENERS.add(entry);
        return () -> LISTENERS.remove(entry);
    }

    /**
     * 清理指定脚本端的旧监听器（在对应端脚本重载前调用，避免内存泄漏与悬空作用域）。
     */
    public static void clearListenersForSide(ScriptType side) {
        LISTENERS.removeIf(entry -> entry.side() == side);
    }

    // ==================== 服务端与客户端生命周期 ====================

    public static void onServerStarted(MinecraftServer server) {
        activeServer = server;
        CommonSyncSavedData saved = CommonSyncSavedData.get(server);
        for (ContainerDef def : DEFINITIONS.values()) {
            if (def.scope() == SyncScope.GLOBAL && def.options().persist()) {
                CompoundTag existing = saved.getEntry(def.key());
                if (existing != null) {
                    Object decoded = SyncValueCodec.fromNbt(existing, server.registryAccess());
                    SERVER_GLOBAL.put(def.key(), mergeDefaults(def.kind(), decoded, def.defaultValue()));
                } else {
                    SERVER_GLOBAL.putIfAbsent(def.key(), SyncValueCodec.deepCopy(def.defaultValue()));
                }
            }
        }
    }

    public static void onServerStopped() {
        activeServer = null;
        SERVER_GLOBAL.clear();
        SERVER_PLAYER.clear();
        DIRTY_GLOBAL.clear();
        DIRTY_PLAYER.clear();
    }

    public static void onServerScriptsReloaded() {
        MinecraftServer server = activeServer;
        if (server == null) {
            return;
        }
        // 为所有在线玩家推送全量最新快照
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendFullSyncToPlayer(player);
        }
    }

    public static void onPlayerLoggedIn(ServerPlayer player) {
        for (ContainerDef def : DEFINITIONS.values()) {
            if (def.scope() == SyncScope.PLAYER) {
                initServerPlayerValue(player, def);
            }
        }
        sendFullSyncToPlayer(player);
    }

    public static void onPlayerClone(ServerPlayer original, ServerPlayer clone) {
        // 先将同 tick 待刷盘的持久化变更写入旧实体 NBT，避免死亡重生瞬间丢失当帧写入
        flushPlayerPersistence(original);
        CompoundTag oldSync = original.getPersistentData().getCompoundOrEmpty(PLAYER_NBT_KEY);
        if (!oldSync.isEmpty()) {
            clone.getPersistentData().put(PLAYER_NBT_KEY, oldSync.copy());
        }
        // 保留内存态并补推给重生后的客户端
        sendFullSyncToPlayer(clone);
    }

    public static void onPlayerLoggedOut(ServerPlayer player) {
        flushPlayerPersistence(player);
        SERVER_PLAYER.remove(player.getUUID());
        DIRTY_PLAYER.remove(player.getUUID());
    }

    public static void onClientLoggedOut() {
        CLIENT_GLOBAL.clear();
        CLIENT_PLAYER.clear();
    }

    /**
     * 每服务端 tick 末尾执行：将本 tick 内所有脏键合并打包发送，并同步落盘持久化数据。
     */
    public static void onServerTickPost(MinecraftServer server) {
        if (activeServer == null) {
            activeServer = server;
        }
        HolderLookup.Provider registries = server.registryAccess();

        // 1. 批处理全服脏键
        if (!DIRTY_GLOBAL.isEmpty()) {
            List<String> keys;
            synchronized (DIRTY_GLOBAL) {
                keys = new ArrayList<>(DIRTY_GLOBAL);
                DIRTY_GLOBAL.clear();
            }
            if (!keys.isEmpty()) {
                Map<String, CompoundTag> encoded = new LinkedHashMap<>();
                CommonSyncSavedData savedData = null;
                for (String key : keys) {
                    CompoundTag nbt = SyncValueCodec.toNbt(SERVER_GLOBAL.get(key), registries);
                    encoded.put(key, nbt);
                    ContainerDef def = DEFINITIONS.get(defId(SyncScope.GLOBAL, key));
                    if (def != null && def.options().persist()) {
                        if (savedData == null) {
                            savedData = CommonSyncSavedData.get(server);
                        }
                        savedData.putEntry(key, nbt);
                    }
                }
                CommonJSNetwork.sendSyncDeltaToAll(server, SyncScope.GLOBAL, encoded);
            }
        }

        // 2. 批处理按玩家脏键
        if (!DIRTY_PLAYER.isEmpty()) {
            List<UUID> uuids = new ArrayList<>(DIRTY_PLAYER.keySet());
            for (UUID uuid : uuids) {
                Set<String> dirtySet = DIRTY_PLAYER.remove(uuid);
                if (dirtySet == null || dirtySet.isEmpty()) {
                    continue;
                }
                ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                Map<String, Object> pMap = SERVER_PLAYER.get(uuid);
                if (player == null || pMap == null) {
                    continue;
                }
                Map<String, CompoundTag> encoded = new LinkedHashMap<>();
                CompoundTag playerNbt = null;
                for (String key : dirtySet) {
                    CompoundTag nbt = SyncValueCodec.toNbt(pMap.get(key), registries);
                    encoded.put(key, nbt);
                    ContainerDef def = DEFINITIONS.get(defId(SyncScope.PLAYER, key));
                    if (def != null && def.options().persist()) {
                        if (playerNbt == null) {
                            playerNbt = player.getPersistentData().getCompoundOrEmpty(PLAYER_NBT_KEY);
                        }
                        playerNbt.put(key, nbt.copy());
                    }
                }
                if (playerNbt != null) {
                    player.getPersistentData().put(PLAYER_NBT_KEY, playerNbt);
                }
                CommonJSNetwork.sendSyncDeltaToPlayer(player, SyncScope.PLAYER, encoded);
            }
        }
    }

    private static void flushPlayerPersistence(ServerPlayer player) {
        Map<String, Object> pMap = SERVER_PLAYER.get(player.getUUID());
        if (pMap == null || pMap.isEmpty()) {
            return;
        }
        CompoundTag playerNbt = player.getPersistentData().getCompoundOrEmpty(PLAYER_NBT_KEY);
        boolean changed = false;
        for (Map.Entry<String, Object> entry : pMap.entrySet()) {
            ContainerDef def = DEFINITIONS.get(defId(SyncScope.PLAYER, entry.getKey()));
            if (def != null && def.options().persist()) {
                playerNbt.put(entry.getKey(), SyncValueCodec.toNbt(entry.getValue(), player.registryAccess()));
                changed = true;
            }
        }
        if (changed) {
            player.getPersistentData().put(PLAYER_NBT_KEY, playerNbt);
        }
    }

    /**
     * 向指定玩家下发全服 + 该玩家专属的完整同步快照。
     */
    public static void sendFullSyncToPlayer(ServerPlayer player) {
        HolderLookup.Provider registries = player.registryAccess();
        Map<String, CompoundTag> globalPayload = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : SERVER_GLOBAL.entrySet()) {
            globalPayload.put(entry.getKey(), SyncValueCodec.toNbt(entry.getValue(), registries));
        }

        Map<String, CompoundTag> playerPayload = new LinkedHashMap<>();
        Map<String, Object> pMap = SERVER_PLAYER.get(player.getUUID());
        if (pMap != null) {
            for (Map.Entry<String, Object> entry : pMap.entrySet()) {
                playerPayload.put(entry.getKey(), SyncValueCodec.toNbt(entry.getValue(), registries));
            }
        }
        CommonJSNetwork.sendSyncFullToPlayer(player, globalPayload, playerPayload);
    }

    // ==================== 客户端网络包接收 ====================

    public static void applyClientFullSync(
            Map<String, CompoundTag> globalTags,
            Map<String, CompoundTag> playerTags,
            @Nullable HolderLookup.Provider registries
    ) {
        CLIENT_GLOBAL.clear();
        CLIENT_PLAYER.clear();

        for (Map.Entry<String, CompoundTag> entry : globalTags.entrySet()) {
            Object val = SyncValueCodec.fromNbt(entry.getValue(), registries);
            if (val != null) {
                CLIENT_GLOBAL.put(entry.getKey(), val);
            }
            fireListeners(ScriptType.CLIENT, SyncScope.GLOBAL, entry.getKey(), null, val);
        }
        for (Map.Entry<String, CompoundTag> entry : playerTags.entrySet()) {
            Object val = SyncValueCodec.fromNbt(entry.getValue(), registries);
            if (val != null) {
                CLIENT_PLAYER.put(entry.getKey(), val);
            }
            fireListeners(ScriptType.CLIENT, SyncScope.PLAYER, entry.getKey(), null, val);
        }
    }

    public static void applyClientDeltaSync(
            SyncScope scope,
            Map<String, CompoundTag> changedTags,
            @Nullable HolderLookup.Provider registries
    ) {
        Map<String, Object> target = scope == SyncScope.GLOBAL ? CLIENT_GLOBAL : CLIENT_PLAYER;
        for (Map.Entry<String, CompoundTag> entry : changedTags.entrySet()) {
            Object val = SyncValueCodec.fromNbt(entry.getValue(), registries);
            if (val == null) {
                target.remove(entry.getKey());
            } else {
                target.put(entry.getKey(), val);
            }
            fireListeners(ScriptType.CLIENT, scope, entry.getKey(), null, val);
        }
    }

    private static void fireListeners(
            ScriptType side,
            SyncScope scope,
            String key,
            @Nullable UUID playerId,
            @Nullable Object canonicalValue
    ) {
        if (LISTENERS.isEmpty()) {
            return;
        }
        List<ListenerEntry> matched = null;
        for (ListenerEntry entry : LISTENERS) {
            if (entry.side() == side && entry.scope() == scope && entry.key().equals(key)) {
                if (scope == SyncScope.PLAYER && entry.playerId() != null && !entry.playerId().equals(playerId)) {
                    continue;
                }
                if (matched == null) {
                    matched = new ArrayList<>();
                }
                matched.add(entry);
            }
        }
        if (matched == null || matched.isEmpty()) {
            return;
        }

        ScriptManager manager = resolveScriptManager(side);
        if (manager == null || manager.contextFactory == null) {
            return;
        }
        KubeJSContext cx = (KubeJSContext) manager.contextFactory.enter();
        Object jsSnapshot = SyncValueCodec.toPlainJs(cx, cx.topLevelScope, canonicalValue);
        for (ListenerEntry entry : matched) {
            try {
                entry.callback().call(cx, cx.topLevelScope, cx.topLevelScope, new Object[]{jsSnapshot, key});
            } catch (Throwable ex) {
                side.console.error("[CommonJS] Sync onChange 回调执行失败 (key=" + key + ")", ex);
            }
        }
    }

    public static @Nullable ScriptManager resolveScriptManager(ScriptType side) {
        return CommonReloadCoordinator.getScriptManager(side);
    }

    public static Map<String, ContainerDef> getDefinitionsView() {
        return Collections.unmodifiableMap(DEFINITIONS);
    }

    public static @Nullable Object getServerGlobalRaw(String key) {
        return SERVER_GLOBAL.get(key);
    }

    public static @Nullable MinecraftServer getActiveServer() {
        return activeServer;
    }
}
