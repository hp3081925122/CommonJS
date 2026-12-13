package com.hp.commonjs.sync;

import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.Undefined;

import java.util.Map;

/**
 * 同步容器声明选项：控制是否持久化到世界/玩家存档以及非持久化数据在 /reload 时是否保留。
 */
public record SyncOptions(boolean persist, boolean keepOnReload) {
    public static final SyncOptions DEFAULT = new SyncOptions(false, false);

    public static SyncOptions parse(Context cx, Object raw) {
        if (raw == null || raw == Undefined.instance) {
            return DEFAULT;
        }
        if (raw instanceof Boolean bool) {
            return new SyncOptions(bool, bool);
        }
        boolean persist = false;
        boolean keepOnReload = false;
        if (raw instanceof Map<?, ?> map) {
            Object p = map.get("persist");
            if (p != null) {
                persist = ScriptRuntime.toBoolean(cx, p);
            }
            Object k = map.get("keepOnReload");
            if (k != null) {
                keepOnReload = ScriptRuntime.toBoolean(cx, k);
            }
            return new SyncOptions(persist, keepOnReload || persist);
        }
        if (raw instanceof Scriptable scriptable) {
            Object p = scriptable.get(cx, "persist", scriptable);
            if (p != Scriptable.NOT_FOUND && p != Undefined.instance) {
                persist = ScriptRuntime.toBoolean(cx, p);
            }
            Object k = scriptable.get(cx, "keepOnReload", scriptable);
            if (k != Scriptable.NOT_FOUND && k != Undefined.instance) {
                keepOnReload = ScriptRuntime.toBoolean(cx, k);
            }
            return new SyncOptions(persist, keepOnReload || persist);
        }
        return DEFAULT;
    }
}
