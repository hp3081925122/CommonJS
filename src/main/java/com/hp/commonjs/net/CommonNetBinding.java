package com.hp.commonjs.net;

import com.hp.commonjs.CommonJS;
import com.hp.commonjs.client.CommonJSClientHandler;
import com.hp.commonjs.kubejs.CommonReloadCoordinator;
import com.hp.commonjs.sync.SyncContainerStore;
import com.hp.commonjs.sync.SyncValueCodec;
import dev.latvian.mods.kubejs.script.KubeJSContext;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Callable;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.Undefined;
import dev.latvian.mods.rhino.Wrapper;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 极简跨端 RPC 通信桥（CommonNet）：
 * 在 common_scripts 一次声明通道名称与限流策略，服务端和客户端共用同一句柄收发任意可序列化数据。
 */
public final class CommonNetBinding {
    private static final int DEFAULT_RATE_LIMIT_PER_SEC = 20;

    private static final Map<String, Integer> CHANNEL_RATE_LIMITS = new ConcurrentHashMap<>();
    private static final Map<String, CopyOnWriteArrayList<Callable>> SERVER_HANDLERS = new ConcurrentHashMap<>();
    private static final Map<String, CopyOnWriteArrayList<Callable>> CLIENT_HANDLERS = new ConcurrentHashMap<>();

    // 每玩家每通道的 1 秒滑动窗口时间戳队列，防止客户端恶意刷包
    private static final Map<String, Deque<Long>> RATE_WINDOWS = new ConcurrentHashMap<>();

    private final ScriptType side;

    public CommonNetBinding(ScriptType side) {
        this.side = side;
    }

    public static void clearHandlersForSide(ScriptType side) {
        if (side == ScriptType.SERVER) {
            SERVER_HANDLERS.clear();
        } else if (side == ScriptType.CLIENT) {
            CLIENT_HANDLERS.clear();
        }
    }

    public static void onPlayerLoggedOut(UUID playerId) {
        String prefix = playerId + "|";
        RATE_WINDOWS.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public static void onServerStopped() {
        RATE_WINDOWS.clear();
    }

    public static void dispatchServerRpc(ServerPlayer player, String channel, CompoundTag rawData) {
        List<Callable> handlers = SERVER_HANDLERS.get(channel);
        if (handlers == null || handlers.isEmpty()) {
            return;
        }
        int limit = CHANNEL_RATE_LIMITS.getOrDefault(channel, DEFAULT_RATE_LIMIT_PER_SEC);
        if (limit > 0 && !tryConsumeRateLimit(player.getUUID(), channel, limit)) {
            CommonJS.LOGGER.warn("[CommonJS] Rate-limited C2S RPC on channel '{}' from player {}", channel, player.getGameProfile().getName());
            return;
        }
        ScriptManager manager = CommonReloadCoordinator.getScriptManager(ScriptType.SERVER);
        if (manager == null || manager.contextFactory == null) {
            return;
        }
        KubeJSContext cx = (KubeJSContext) manager.contextFactory.enter();
        Object canonical = SyncValueCodec.fromNbt(rawData, player.registryAccess());
        Object jsData = SyncValueCodec.toPlainJs(cx, cx.topLevelScope, canonical);
        Object jsPlayer = cx.javaToJS(player, cx.topLevelScope);

        for (Callable handler : handlers) {
            try {
                handler.call(cx, cx.topLevelScope, cx.topLevelScope, new Object[]{jsPlayer, jsData, channel});
            } catch (Throwable ex) {
                ScriptType.SERVER.console.error("[CommonJS] CommonNet 服务端处理器异常 (channel=" + channel + ")", ex);
            }
        }
    }

    public static void dispatchClientRpc(String channel, CompoundTag rawData, @Nullable HolderLookup.Provider registries) {
        List<Callable> handlers = CLIENT_HANDLERS.get(channel);
        if (handlers == null || handlers.isEmpty()) {
            return;
        }
        ScriptManager manager = CommonReloadCoordinator.getScriptManager(ScriptType.CLIENT);
        if (manager == null || manager.contextFactory == null) {
            return;
        }
        KubeJSContext cx = (KubeJSContext) manager.contextFactory.enter();
        Object canonical = SyncValueCodec.fromNbt(rawData, registries);
        Object jsData = SyncValueCodec.toPlainJs(cx, cx.topLevelScope, canonical);

        for (Callable handler : handlers) {
            try {
                handler.call(cx, cx.topLevelScope, cx.topLevelScope, new Object[]{jsData, channel});
            } catch (Throwable ex) {
                ScriptType.CLIENT.console.error("[CommonJS] CommonNet 客户端处理器异常 (channel=" + channel + ")", ex);
            }
        }
    }

    private static boolean tryConsumeRateLimit(UUID playerId, String channel, int maxPerSecond) {
        long now = System.currentTimeMillis();
        String key = playerId + "|" + channel;
        Deque<Long> window = RATE_WINDOWS.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() >= 1000L) {
                window.pollFirst();
            }
            if (window.size() >= maxPerSecond) {
                return false;
            }
            window.addLast(now);
            return true;
        }
    }

    public Scriptable buildNamespaceObject(Context cx, Scriptable scope) {
        Scriptable ns = cx.newObject(scope);
        ns.put(cx, "channel", ns, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (args.length == 0 || args[0] == null || args[0] == Undefined.INSTANCE) {
                    throw ScriptRuntime.typeError(callCx, "CommonNet.channel(name, options?) 必须传入通道名");
                }
                String channel = callCx.toString(args[0]).trim();
                if (channel.isEmpty() || channel.length() > 128) {
                    throw ScriptRuntime.typeError(callCx, "CommonNet 通道名长度必须在 1~128 之间: " + channel);
                }
                int rateLimit = parseRateLimit(callCx, args.length >= 2 ? args[1] : null);
                CHANNEL_RATE_LIMITS.put(channel, rateLimit);
                return createChannelHandle(callCx, callScope, channel);
            }
        });
        return ns;
    }

    private static int parseRateLimit(Context cx, @Nullable Object options) {
        if (options == null || options == Undefined.INSTANCE) {
            return DEFAULT_RATE_LIMIT_PER_SEC;
        }
        if (options instanceof Number num) {
            return Math.max(0, num.intValue());
        }
        if (options instanceof Map<?, ?> map) {
            Object raw = map.get("rateLimitPerSecond");
            if (raw != null) {
                return Math.max(0, (int) cx.toNumber(raw));
            }
        } else if (options instanceof Scriptable s) {
            Object raw = s.get(cx, "rateLimitPerSecond", s);
            if (raw != Scriptable.NOT_FOUND && raw != Undefined.INSTANCE) {
                return Math.max(0, (int) cx.toNumber(raw));
            }
        }
        return DEFAULT_RATE_LIMIT_PER_SEC;
    }

    private Scriptable createChannelHandle(Context cx, Scriptable scope, String channel) {
        Scriptable handle = cx.newObject(scope);
        handle.put(cx, "name", handle, channel);

        handle.put(cx, "onServer", handle, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (side != ScriptType.SERVER) {
                    return Undefined.INSTANCE;
                }
                if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                    throw ScriptRuntime.typeError(callCx, "onServer 需要传入处理器函数 (player, data) => ...");
                }
                CopyOnWriteArrayList<Callable> list = SERVER_HANDLERS.computeIfAbsent(channel, k -> new CopyOnWriteArrayList<>());
                list.add(cb);
                return wrapUnsub(() -> list.remove(cb));
            }
        });

        handle.put(cx, "onClient", handle, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (side != ScriptType.CLIENT) {
                    return Undefined.INSTANCE;
                }
                if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                    throw ScriptRuntime.typeError(callCx, "onClient 需要传入处理器函数 (data) => ...");
                }
                CopyOnWriteArrayList<Callable> list = CLIENT_HANDLERS.computeIfAbsent(channel, k -> new CopyOnWriteArrayList<>());
                list.add(cb);
                return wrapUnsub(() -> list.remove(cb));
            }
        });

        handle.put(cx, "sendToServer", handle, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (side != ScriptType.CLIENT) {
                    throw ScriptRuntime.typeError(callCx, "sendToServer 仅可在客户端脚本中调用");
                }
                Object canonical = args.length > 0 ? SyncValueCodec.normalizeFromJs(callCx, args[0]) : null;
                CompoundTag tag = SyncValueCodec.toNbt(canonical, CommonJSClientHandler.getClientRegistries());
                CommonJSNetwork.sendRpcToServer(channel, tag);
                return Undefined.INSTANCE;
            }
        });

        handle.put(cx, "sendTo", handle, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                ensureServer(callCx, "sendTo");
                if (args.length < 1) {
                    throw ScriptRuntime.typeError(callCx, "sendTo(player, data) 缺少玩家参数");
                }
                Object rawPlayer = args[0] instanceof Wrapper w ? w.unwrap() : args[0];
                if (!(rawPlayer instanceof ServerPlayer serverPlayer)) {
                    throw ScriptRuntime.typeError(callCx, "sendTo 的第一个参数必须是 ServerPlayer");
                }
                Object canonical = args.length >= 2 ? SyncValueCodec.normalizeFromJs(callCx, args[1]) : null;
                CompoundTag tag = SyncValueCodec.toNbt(canonical, serverPlayer.registryAccess());
                CommonJSNetwork.sendRpcToPlayer(serverPlayer, channel, tag);
                return Undefined.INSTANCE;
            }
        });

        handle.put(cx, "sendToAll", handle, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                ensureServer(callCx, "sendToAll");
                MinecraftServer server = SyncContainerStore.getActiveServer();
                if (server == null) {
                    return Undefined.INSTANCE;
                }
                Object canonical = args.length > 0 ? SyncValueCodec.normalizeFromJs(callCx, args[0]) : null;
                CompoundTag tag = SyncValueCodec.toNbt(canonical, server.registryAccess());
                CommonJSNetwork.sendRpcToAll(server, channel, tag);
                return Undefined.INSTANCE;
            }
        });

        handle.put(cx, "sendToDimension", handle, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                ensureServer(callCx, "sendToDimension");
                if (args.length < 1) {
                    throw ScriptRuntime.typeError(callCx, "sendToDimension(serverLevel, data) 缺少维度参数");
                }
                Object rawLevel = args[0] instanceof Wrapper w ? w.unwrap() : args[0];
                if (!(rawLevel instanceof ServerLevel serverLevel)) {
                    throw ScriptRuntime.typeError(callCx, "sendToDimension 的第一个参数必须是 ServerLevel");
                }
                Object canonical = args.length >= 2 ? SyncValueCodec.normalizeFromJs(callCx, args[1]) : null;
                CompoundTag tag = SyncValueCodec.toNbt(canonical, serverLevel.registryAccess());
                CommonJSNetwork.sendRpcToDimension(serverLevel, channel, tag);
                return Undefined.INSTANCE;
            }
        });

        handle.put(cx, "sendToTracking", handle, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                ensureServer(callCx, "sendToTracking");
                if (args.length < 1) {
                    throw ScriptRuntime.typeError(callCx, "sendToTracking(entity, data) 缺少实体参数");
                }
                Object rawEntity = args[0] instanceof Wrapper w ? w.unwrap() : args[0];
                if (!(rawEntity instanceof Entity entity)) {
                    throw ScriptRuntime.typeError(callCx, "sendToTracking 的第一个参数必须是 Entity");
                }
                Object canonical = args.length >= 2 ? SyncValueCodec.normalizeFromJs(callCx, args[1]) : null;
                CompoundTag tag = SyncValueCodec.toNbt(canonical, entity.registryAccess());
                CommonJSNetwork.sendRpcToTracking(entity, channel, tag);
                return Undefined.INSTANCE;
            }
        });

        return handle;
    }

    private void ensureServer(Context cx, String methodName) {
        if (side != ScriptType.SERVER) {
            throw ScriptRuntime.typeError(cx, methodName + " 仅可在服务端脚本中调用");
        }
    }

    private static BaseFunction wrapUnsub(Runnable unsub) {
        return new BaseFunction() {
            @Override
            public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                unsub.run();
                return Undefined.INSTANCE;
            }
        };
    }
}
