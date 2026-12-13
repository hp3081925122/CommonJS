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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rhino 原生托管同步对象（SyncObject）：
 * 支持 obj.field / obj['field'] / delete obj.field / Object.keys(obj) / for...in 与嵌套对象脏追踪；
 * 控制方法统一采用 $ 前缀（$onChange/$assign/$replace/$clear/$toObject 等），避免与普通数据键名冲突。
 */
public final class SyncedObjectJS extends ScriptableObject {
    private final ScriptType side;
    private final SyncScope scope;
    private final String rootKey;
    private final @Nullable UUID playerId;
    private final @Nullable Map<String, Object> directChildMap;

    public SyncedObjectJS(ScriptType side, SyncScope scope, String rootKey, @Nullable UUID playerId) {
        this(side, scope, rootKey, playerId, null);
    }

    SyncedObjectJS(ScriptType side, SyncScope scope, String rootKey, @Nullable UUID playerId, @Nullable Map<String, Object> directChildMap) {
        this.side = side;
        this.scope = scope;
        this.rootKey = rootKey;
        this.playerId = playerId;
        this.directChildMap = directChildMap;
    }

    @Override
    public String getClassName() {
        return "SyncObject";
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> backingMap() {
        if (directChildMap != null) {
            return directChildMap;
        }
        Object current = SyncContainerStore.getValue(side, scope, rootKey, playerId);
        if (current instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        LinkedHashMap<String, Object> empty = new LinkedHashMap<>();
        if (side == ScriptType.SERVER) {
            SyncContainerStore.setValue(null, side, scope, rootKey, playerId, empty);
        }
        return empty;
    }

    public Map<String, Object> snapshotMap() {
        return new LinkedHashMap<>(backingMap());
    }

    public String getRootKey() {
        return rootKey;
    }

    public ScriptType getSide() {
        return side;
    }

    public SyncScope getScope() {
        return scope;
    }

    public @Nullable UUID getPlayerId() {
        return playerId;
    }

    private void notifyMutated() {
        SyncContainerStore.markDirty(side, scope, rootKey, playerId);
    }

    @SuppressWarnings("unchecked")
    private Object wrapForRead(Context cx, Scriptable scopeObj, @Nullable Object canonical) {
        if (canonical instanceof List<?> childList) {
            SyncedArrayJS child = new SyncedArrayJS(side, scope, rootKey, playerId, (List<Object>) childList);
            child.setParentScope(getParentScope() != null ? getParentScope() : scopeObj);
            return child;
        }
        if (canonical instanceof Map<?, ?> childMap) {
            SyncedObjectJS child = new SyncedObjectJS(side, scope, rootKey, playerId, (Map<String, Object>) childMap);
            child.setParentScope(getParentScope() != null ? getParentScope() : scopeObj);
            return child;
        }
        return SyncValueCodec.toPlainJs(cx, scopeObj, canonical);
    }

    @Override
    public boolean has(Context cx, String name, Scriptable start) {
        return backingMap().containsKey(name);
    }

    @Override
    public Object get(Context cx, String name, Scriptable start) {
        Map<String, Object> map = backingMap();
        if (map.containsKey(name)) {
            return wrapForRead(cx, start, map.get(name));
        }
        if ("$key".equals(name)) {
            return rootKey;
        }
        if ("$readOnly".equals(name)) {
            return side != ScriptType.SERVER;
        }
        BaseFunction fn = resolveControlMethod(name);
        if (fn != null) {
            return fn;
        }
        return NOT_FOUND;
    }

    @Override
    public void put(Context cx, String name, Scriptable start, Object value) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
        Object normalized = SyncValueCodec.normalizeFromJs(cx, value);
        backingMap().put(name, normalized);
        notifyMutated();
    }

    @Override
    public void delete(Context cx, String name) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
        Map<String, Object> map = backingMap();
        if (map.containsKey(name)) {
            map.remove(name);
            notifyMutated();
        }
    }

    @Override
    public Object[] getIds(Context cx) {
        return backingMap().keySet().toArray();
    }

    @Override
    public Object getDefaultValue(Context cx, DefaultValueTypeHint typeHint) {
        return "[SyncObject " + rootKey + "]";
    }

    public void assignFromJs(Context cx, Object patchRaw) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
        Object normalized = SyncValueCodec.normalizeFromJs(cx, patchRaw);
        if (!(normalized instanceof Map<?, ?> patchMap)) {
            throw ScriptRuntime.typeError(cx, "$assign 需要传入普通对象参数");
        }
        Map<String, Object> map = backingMap();
        for (Map.Entry<?, ?> entry : patchMap.entrySet()) {
            map.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        notifyMutated();
    }

    public void replaceFromJs(Context cx, Object nextRaw) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
        Object normalized = SyncValueCodec.normalizeFromJs(cx, nextRaw);
        if (!(normalized instanceof Map<?, ?> nextMap)) {
            throw ScriptRuntime.typeError(cx, "$replace 需要传入普通对象参数");
        }
        Map<String, Object> map = backingMap();
        map.clear();
        for (Map.Entry<?, ?> entry : nextMap.entrySet()) {
            map.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        notifyMutated();
    }

    public void clearAll(@Nullable Context cx) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
        Map<String, Object> map = backingMap();
        if (!map.isEmpty()) {
            map.clear();
            notifyMutated();
        }
    }

    public void clearAll() {
        clearAll(null);
    }

    private @Nullable BaseFunction resolveControlMethod(String name) {
        return switch (name) {
            case "$onChange" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        throw ScriptRuntime.typeError(cx, "$onChange 需要传入回调函数");
                    }
                    Runnable unsub = SyncContainerStore.addListener(side, scope, rootKey, playerId, cb);
                    return new BaseFunction() {
                        @Override
                        public Object call(Context uCx, Scriptable uScope, Scriptable uThis, Object[] uArgs) {
                            unsub.run();
                            return Undefined.INSTANCE;
                        }
                    };
                }
            };
            case "$assign" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length > 0) {
                        assignFromJs(cx, args[0]);
                    }
                    return SyncedObjectJS.this;
                }
            };
            case "$replace" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    replaceFromJs(cx, args.length > 0 ? args[0] : new LinkedHashMap<>());
                    return SyncedObjectJS.this;
                }
            };
            case "$clear" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    clearAll(cx);
                    return SyncedObjectJS.this;
                }
            };
            case "$has" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    return args.length > 0 && backingMap().containsKey(cx.toString(args[0]));
                }
            };
            case "$keys" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    return cx.newArray(scopeObj, backingMap().keySet().toArray());
                }
            };
            case "$values" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    return SyncValueCodec.toPlainJs(cx, scopeObj, new java.util.ArrayList<>(backingMap().values()));
                }
            };
            case "$entries" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    Map<String, Object> snapshot = snapshotMap();
                    Object[] rows = new Object[snapshot.size()];
                    int i = 0;
                    for (Map.Entry<String, Object> e : snapshot.entrySet()) {
                        rows[i++] = cx.newArray(scopeObj, new Object[]{e.getKey(), SyncValueCodec.toPlainJs(cx, scopeObj, e.getValue())});
                    }
                    return cx.newArray(scopeObj, rows);
                }
            };
            case "$toObject", "toJSON" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    return SyncValueCodec.toPlainJs(cx, scopeObj, snapshotMap());
                }
            };
            case "toString" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    return "[SyncObject " + rootKey + " " + SyncValueCodec.summarize(backingMap()) + "]";
                }
            };
            default -> null;
        };
    }
}
