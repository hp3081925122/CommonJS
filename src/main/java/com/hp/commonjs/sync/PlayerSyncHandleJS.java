package com.hp.commonjs.sync;

import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Callable;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.ScriptableObject;
import dev.latvian.mods.rhino.Undefined;
import dev.latvian.mods.rhino.Wrapper;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/**
 * 按玩家隔离的同步句柄（SyncPlayerArray / SyncPlayerObject / SyncPlayerValue）：
 * 服务端通过 .of(player) 读取/修改指定玩家的数据，客户端直接通过 .local 读取本地玩家镜像。
 */
public final class PlayerSyncHandleJS extends ScriptableObject {
    private final ScriptType side;
    private final String key;
    private final SyncKind kind;

    public PlayerSyncHandleJS(ScriptType side, String key, SyncKind kind) {
        this.side = side;
        this.key = key;
        this.kind = kind;
    }

    @Override
    public String getClassName() {
        return "PlayerSyncHandle";
    }

    private Object createHandleFor(Scriptable scopeObj, UUID playerId) {
        ScriptableObject handle = switch (kind) {
            case ARRAY -> new SyncedArrayJS(side, SyncScope.PLAYER, key, playerId);
            case OBJECT -> new SyncedObjectJS(side, SyncScope.PLAYER, key, playerId);
            case VALUE -> new SyncedValueJS(side, SyncScope.PLAYER, key, playerId);
        };
        handle.setParentScope(getParentScope() != null ? getParentScope() : scopeObj);
        return handle;
    }

    private UUID extractPlayerUuid(Context cx, Object raw) {
        Object unwrapped = raw instanceof Wrapper w ? w.unwrap() : raw;
        if (unwrapped instanceof Player player) {
            return player.getUUID();
        }
        if (unwrapped instanceof UUID uuid) {
            return uuid;
        }
        if (unwrapped instanceof CharSequence cs) {
            try {
                return UUID.fromString(cs.toString().trim());
            } catch (IllegalArgumentException ex) {
                throw ScriptRuntime.typeError(cx, "of(player) 传入的玩家 UUID 格式非法: " + cs);
            }
        }
        throw ScriptRuntime.typeError(cx, "of(player) 需要传入 Player 实例或玩家 UUID 字符串，实际为: " + raw);
    }

    @Override
    public Object get(Context cx, String name, Scriptable start) {
        return switch (name) {
            case "$key" -> key;
            case "local" -> {
                if (side == ScriptType.SERVER) {
                    throw ScriptRuntime.typeError(cx, "服务端没有单一本地玩家，请使用 .of(player) 访问指定玩家数据: " + key);
                }
                yield createHandleFor(start, null);
            }
            case "of" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    if (side == ScriptType.CLIENT) {
                        return createHandleFor(callScope, null);
                    }
                    if (args.length == 0 || args[0] == null || args[0] == Undefined.INSTANCE) {
                        throw ScriptRuntime.typeError(callCx, "of(player) 缺少玩家参数");
                    }
                    UUID uuid = extractPlayerUuid(callCx, args[0]);
                    return createHandleFor(callScope, uuid);
                }
            };
            case "onLocalChange", "onChange" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        throw ScriptRuntime.typeError(callCx, "onLocalChange 需要传入回调函数");
                    }
                    Runnable unsub = SyncContainerStore.addListener(side, SyncScope.PLAYER, key, null, cb);
                    return new BaseFunction() {
                        @Override
                        public Object call(Context uCx, Scriptable uScope, Scriptable uThis, Object[] uArgs) {
                            unsub.run();
                            return Undefined.INSTANCE;
                        }
                    };
                }
            };
            default -> NOT_FOUND;
        };
    }
}
