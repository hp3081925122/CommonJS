package com.hp.commonjs.sync;

import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Callable;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.ScriptableObject;
import dev.latvian.mods.rhino.Undefined;
import dev.latvian.mods.rhino.util.DefaultValueTypeHint;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 单值同步容器（SyncValue）：通过 .value / .get() / .set(v) / .onChange(fn) 读写跨端同步单值。
 */
public final class SyncedValueJS extends ScriptableObject {
    private final ScriptType side;
    private final SyncScope scope;
    private final String key;
    private final @Nullable UUID playerId;

    public SyncedValueJS(ScriptType side, SyncScope scope, String key, @Nullable UUID playerId) {
        this.side = side;
        this.scope = scope;
        this.key = key;
        this.playerId = playerId;
    }

    @Override
    public String getClassName() {
        return "SyncValue";
    }

    public @Nullable Object getRawValue() {
        return SyncContainerStore.getValue(side, scope, key, playerId);
    }

    @Override
    public boolean has(Context cx, String name, Scriptable start) {
        return "value".equals(name) || "$key".equals(name) || "$readOnly".equals(name)
                || "get".equals(name) || "set".equals(name) || "onChange".equals(name) || "toJSON".equals(name);
    }

    @Override
    public Object get(Context cx, String name, Scriptable start) {
        return switch (name) {
            case "value" -> SyncValueCodec.toPlainJs(cx, start, getRawValue());
            case "$key" -> key;
            case "$readOnly" -> side != ScriptType.SERVER;
            case "get", "toJSON" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    return SyncValueCodec.toPlainJs(callCx, callScope, getRawValue());
                }
            };
            case "set" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    Object next = args.length > 0 ? SyncValueCodec.normalizeFromJs(callCx, args[0]) : null;
                    SyncContainerStore.setValue(callCx, side, scope, key, playerId, next);
                    return SyncedValueJS.this;
                }
            };
            case "onChange" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        throw ScriptRuntime.typeError(callCx, "onChange 需要传入回调函数");
                    }
                    Runnable unsub = SyncContainerStore.addListener(side, scope, key, playerId, cb);
                    return new BaseFunction() {
                        @Override
                        public Object call(Context uCx, Scriptable uScope, Scriptable uThis, Object[] uArgs) {
                            unsub.run();
                            return Undefined.INSTANCE;
                        }
                    };
                }
            };
            case "toString" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    return String.valueOf(getRawValue());
                }
            };
            default -> NOT_FOUND;
        };
    }

    @Override
    public void put(Context cx, String name, Scriptable start, Object value) {
        if ("value".equals(name)) {
            Object next = SyncValueCodec.normalizeFromJs(cx, value);
            SyncContainerStore.setValue(cx, side, scope, key, playerId, next);
            return;
        }
        throw ScriptRuntime.typeError(cx, "SyncValue 仅支持写入 .value 属性，不支持: " + name);
    }

    @Override
    public Object getDefaultValue(Context cx, DefaultValueTypeHint typeHint) {
        Object raw = getRawValue();
        return raw == null ? "null" : raw;
    }
}
