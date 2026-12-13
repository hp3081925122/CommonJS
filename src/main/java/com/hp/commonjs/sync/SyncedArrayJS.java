package com.hp.commonjs.sync;

import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Callable;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.ScriptableObject;
import dev.latvian.mods.rhino.Symbol;
import dev.latvian.mods.rhino.SymbolKey;
import dev.latvian.mods.rhino.SymbolScriptable;
import dev.latvian.mods.rhino.Undefined;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rhino 原生托管同步数组（SyncArray，1.20.1 Forge）：
 * 直接实现 ScriptableObject 与 SymbolScriptable，支持 arr[i]、arr.length、for...of 与标准数组方法；
 * 服务端变更自动标脏并按 tick 批处理同步到客户端，客户端为实时只读镜像并支持 onChange 监听。
 */
public final class SyncedArrayJS extends ScriptableObject implements SymbolScriptable {
    private final ScriptType side;
    private final SyncScope scope;
    private final String rootKey;
    private final @Nullable UUID playerId;
    private final @Nullable List<Object> directChildList;

    /**
     * 构造根级同步数组句柄（始终实时读取仓库中的最新列表，客户端重载或全量同步后引用不失效）。
     */
    public SyncedArrayJS(ScriptType side, SyncScope scope, String rootKey, @Nullable UUID playerId) {
        this(side, scope, rootKey, playerId, null);
    }

    /**
     * 构造嵌套子数组句柄（指向父容器内的列表实例，写入时自动标脏根 key）。
     */
    SyncedArrayJS(ScriptType side, SyncScope scope, String rootKey, @Nullable UUID playerId, @Nullable List<Object> directChildList) {
        this.side = side;
        this.scope = scope;
        this.rootKey = rootKey;
        this.playerId = playerId;
        this.directChildList = directChildList;
    }

    @Override
    public String getClassName() {
        return "SyncArray";
    }

    @SuppressWarnings("unchecked")
    private List<Object> backingList() {
        if (directChildList != null) {
            return directChildList;
        }
        Object current = SyncContainerStore.getValue(side, scope, rootKey, playerId);
        if (current instanceof List<?> list) {
            return (List<Object>) list;
        }
        ArrayList<Object> empty = new ArrayList<>();
        if (side == ScriptType.SERVER) {
            SyncContainerStore.setValue(null, side, scope, rootKey, playerId, empty);
        }
        return empty;
    }

    public List<Object> snapshotList() {
        return new ArrayList<>(backingList());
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
    public boolean has(Context cx, int index, Scriptable start) {
        return index >= 0 && index < backingList().size();
    }

    @Override
    public boolean has(Context cx, String name, Scriptable start) {
        if ("length".equals(name) || "$key".equals(name) || "$readOnly".equals(name)) {
            return true;
        }
        if (resolveMethod(name) != null) {
            return true;
        }
        return super.has(cx, name, start);
    }

    @Override
    public boolean has(Context cx, Symbol key, Scriptable start) {
        return SymbolKey.ITERATOR.equals(key) || SymbolKey.TO_STRING_TAG.equals(key);
    }

    @Override
    public Object get(Context cx, int index, Scriptable start) {
        List<Object> list = backingList();
        if (index < 0 || index >= list.size()) {
            return NOT_FOUND;
        }
        return wrapForRead(cx, start, list.get(index));
    }

    @Override
    public Object get(Context cx, String name, Scriptable start) {
        if ("length".equals(name)) {
            return backingList().size();
        }
        if ("$key".equals(name)) {
            return rootKey;
        }
        if ("$readOnly".equals(name)) {
            return side != ScriptType.SERVER;
        }
        BaseFunction fn = resolveMethod(name);
        if (fn != null) {
            return fn;
        }
        return super.get(cx, name, start);
    }

    @Override
    public Object get(Context cx, Symbol key, Scriptable start) {
        if (SymbolKey.TO_STRING_TAG.equals(key)) {
            return "SyncArray";
        }
        if (SymbolKey.ITERATOR.equals(key)) {
            return new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    return createIterator(callCx, callScope);
                }
            };
        }
        return NOT_FOUND;
    }

    @Override
    public void put(Context cx, int index, Scriptable start, Object value) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
        if (index < 0) {
            throw ScriptRuntime.typeError(cx, "同步数组索引不能为负数: " + index);
        }
        Object normalized = SyncValueCodec.normalizeFromJs(cx, value);
        List<Object> list = backingList();
        while (list.size() <= index) {
            list.add(null);
        }
        list.set(index, normalized);
        notifyMutated();
    }

    @Override
    public void put(Context cx, String name, Scriptable start, Object value) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
        if ("length".equals(name)) {
            int targetLen = Math.max(0, (int) ScriptRuntime.toNumber(cx, value));
            List<Object> list = backingList();
            while (list.size() > targetLen) {
                list.remove(list.size() - 1);
            }
            while (list.size() < targetLen) {
                list.add(null);
            }
            notifyMutated();
            return;
        }
        throw ScriptRuntime.typeError(cx, "SyncArray 不支持自定义命名属性赋值: " + name);
    }

    @Override
    public void put(Context cx, Symbol key, Scriptable start, Object value) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
    }

    @Override
    public void delete(Context cx, int index) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
        List<Object> list = backingList();
        if (index >= 0 && index < list.size()) {
            list.set(index, null);
            notifyMutated();
        }
    }

    @Override
    public void delete(Context cx, Symbol key) {
        SyncContainerStore.ensureWritable(cx, side, rootKey);
    }

    @Override
    public Object[] getIds(Context cx) {
        int size = backingList().size();
        Object[] ids = new Object[size];
        for (int i = 0; i < size; i++) {
            ids[i] = i;
        }
        return ids;
    }

    @Override
    public Object getDefaultValue(Context cx, Class<?> typeHint) {
        return toJoinedString(cx, ",");
    }

    private Scriptable createIterator(Context cx, Scriptable scopeObj) {
        List<Object> snapshot = snapshotList();
        int[] cursor = new int[]{0};
        Scriptable iter = cx.newObject(scopeObj);
        iter.put(cx, "next", iter, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                Scriptable step = callCx.newObject(callScope);
                if (cursor[0] < snapshot.size()) {
                    Object elem = wrapForRead(callCx, callScope, snapshot.get(cursor[0]++));
                    step.put(callCx, "value", step, elem);
                    step.put(callCx, "done", step, false);
                } else {
                    step.put(callCx, "value", step, Undefined.instance);
                    step.put(callCx, "done", step, true);
                }
                return step;
            }
        });
        return iter;
    }

    private @Nullable BaseFunction resolveMethod(String name) {
        return switch (name) {
            case "push" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    SyncContainerStore.ensureWritable(cx, side, rootKey);
                    List<Object> list = backingList();
                    for (Object arg : args) {
                        list.add(SyncValueCodec.normalizeFromJs(cx, arg));
                    }
                    notifyMutated();
                    return list.size();
                }
            };
            case "pop" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    SyncContainerStore.ensureWritable(cx, side, rootKey);
                    List<Object> list = backingList();
                    if (list.isEmpty()) {
                        return Undefined.instance;
                    }
                    Object removed = list.remove(list.size() - 1);
                    notifyMutated();
                    return SyncValueCodec.toPlainJs(cx, scopeObj, removed);
                }
            };
            case "shift" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    SyncContainerStore.ensureWritable(cx, side, rootKey);
                    List<Object> list = backingList();
                    if (list.isEmpty()) {
                        return Undefined.instance;
                    }
                    Object removed = list.remove(0);
                    notifyMutated();
                    return SyncValueCodec.toPlainJs(cx, scopeObj, removed);
                }
            };
            case "unshift" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    SyncContainerStore.ensureWritable(cx, side, rootKey);
                    List<Object> list = backingList();
                    for (int i = args.length - 1; i >= 0; i--) {
                        list.add(0, SyncValueCodec.normalizeFromJs(cx, args[i]));
                    }
                    notifyMutated();
                    return list.size();
                }
            };
            case "splice" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    SyncContainerStore.ensureWritable(cx, side, rootKey);
                    List<Object> list = backingList();
                    int size = list.size();
                    if (args.length == 0) {
                        return cx.newArray(scopeObj, 0);
                    }
                    int start = (int) ScriptRuntime.toNumber(cx, args[0]);
                    if (start < 0) {
                        start = Math.max(size + start, 0);
                    } else {
                        start = Math.min(start, size);
                    }
                    int deleteCount = args.length >= 2
                            ? Math.min(Math.max((int) ScriptRuntime.toNumber(cx, args[1]), 0), size - start)
                            : (size - start);
                    List<Object> removed = new ArrayList<>(deleteCount);
                    for (int i = 0; i < deleteCount; i++) {
                        removed.add(list.remove(start));
                    }
                    for (int i = 2; i < args.length; i++) {
                        list.add(start + (i - 2), SyncValueCodec.normalizeFromJs(cx, args[i]));
                    }
                    notifyMutated();
                    return SyncValueCodec.toPlainJs(cx, scopeObj, removed);
                }
            };
            case "set" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length < 2) {
                        throw ScriptRuntime.typeError(cx, "set(index, value) 需要 2 个参数");
                    }
                    put(cx, (int) ScriptRuntime.toNumber(cx, args[0]), SyncedArrayJS.this, args[1]);
                    return SyncedArrayJS.this;
                }
            };
            case "clear", "$clear" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    SyncContainerStore.ensureWritable(cx, side, rootKey);
                    List<Object> list = backingList();
                    if (!list.isEmpty()) {
                        list.clear();
                        notifyMutated();
                    }
                    return SyncedArrayJS.this;
                }
            };
            case "replaceAll", "$replace" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    SyncContainerStore.ensureWritable(cx, side, rootKey);
                    Object normalized = args.length > 0 ? SyncValueCodec.normalizeFromJs(cx, args[0]) : new ArrayList<>();
                    if (!(normalized instanceof List<?> newItems)) {
                        throw ScriptRuntime.typeError(cx, "replaceAll 需要传入数组参数");
                    }
                    List<Object> list = backingList();
                    list.clear();
                    list.addAll(newItems);
                    notifyMutated();
                    return SyncedArrayJS.this;
                }
            };
            case "includes" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    Object target = args.length > 0 ? SyncValueCodec.normalizeFromJs(cx, args[0]) : null;
                    for (Object elem : backingList()) {
                        if (SyncValueCodec.valuesEqual(elem, target)) {
                            return true;
                        }
                    }
                    return false;
                }
            };
            case "indexOf" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    Object target = args.length > 0 ? SyncValueCodec.normalizeFromJs(cx, args[0]) : null;
                    List<Object> list = backingList();
                    for (int i = 0; i < list.size(); i++) {
                        if (SyncValueCodec.valuesEqual(list.get(i), target)) {
                            return i;
                        }
                    }
                    return -1;
                }
            };
            case "lastIndexOf" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    Object target = args.length > 0 ? SyncValueCodec.normalizeFromJs(cx, args[0]) : null;
                    List<Object> list = backingList();
                    for (int i = list.size() - 1; i >= 0; i--) {
                        if (SyncValueCodec.valuesEqual(list.get(i), target)) {
                            return i;
                        }
                    }
                    return -1;
                }
            };
            case "forEach" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        return Undefined.instance;
                    }
                    List<Object> snapshot = snapshotList();
                    for (int i = 0; i < snapshot.size(); i++) {
                        cb.call(cx, scopeObj, thisObj, new Object[]{wrapForRead(cx, scopeObj, snapshot.get(i)), i, SyncedArrayJS.this});
                    }
                    return Undefined.instance;
                }
            };
            case "map" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        return cx.newArray(scopeObj, 0);
                    }
                    List<Object> snapshot = snapshotList();
                    Object[] out = new Object[snapshot.size()];
                    for (int i = 0; i < snapshot.size(); i++) {
                        out[i] = cb.call(cx, scopeObj, thisObj, new Object[]{wrapForRead(cx, scopeObj, snapshot.get(i)), i, SyncedArrayJS.this});
                    }
                    return cx.newArray(scopeObj, out);
                }
            };
            case "filter" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        return cx.newArray(scopeObj, 0);
                    }
                    List<Object> snapshot = snapshotList();
                    List<Object> out = new ArrayList<>();
                    for (int i = 0; i < snapshot.size(); i++) {
                        Object elem = wrapForRead(cx, scopeObj, snapshot.get(i));
                        if (ScriptRuntime.toBoolean(cx, cb.call(cx, scopeObj, thisObj, new Object[]{elem, i, SyncedArrayJS.this}))) {
                            out.add(SyncValueCodec.toPlainJs(cx, scopeObj, snapshot.get(i)));
                        }
                    }
                    return cx.newArray(scopeObj, out.toArray());
                }
            };
            case "find" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        return Undefined.instance;
                    }
                    List<Object> snapshot = snapshotList();
                    for (int i = 0; i < snapshot.size(); i++) {
                        Object elem = wrapForRead(cx, scopeObj, snapshot.get(i));
                        if (ScriptRuntime.toBoolean(cx, cb.call(cx, scopeObj, thisObj, new Object[]{elem, i, SyncedArrayJS.this}))) {
                            return elem;
                        }
                    }
                    return Undefined.instance;
                }
            };
            case "some" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        return false;
                    }
                    List<Object> snapshot = snapshotList();
                    for (int i = 0; i < snapshot.size(); i++) {
                        Object elem = wrapForRead(cx, scopeObj, snapshot.get(i));
                        if (ScriptRuntime.toBoolean(cx, cb.call(cx, scopeObj, thisObj, new Object[]{elem, i, SyncedArrayJS.this}))) {
                            return true;
                        }
                    }
                    return false;
                }
            };
            case "every" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        return true;
                    }
                    List<Object> snapshot = snapshotList();
                    for (int i = 0; i < snapshot.size(); i++) {
                        Object elem = wrapForRead(cx, scopeObj, snapshot.get(i));
                        if (!ScriptRuntime.toBoolean(cx, cb.call(cx, scopeObj, thisObj, new Object[]{elem, i, SyncedArrayJS.this}))) {
                            return false;
                        }
                    }
                    return true;
                }
            };
            case "slice" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    List<Object> snapshot = snapshotList();
                    int size = snapshot.size();
                    int from = args.length >= 1 ? (int) ScriptRuntime.toNumber(cx, args[0]) : 0;
                    int to = args.length >= 2 && args[1] != Undefined.instance ? (int) ScriptRuntime.toNumber(cx, args[1]) : size;
                    if (from < 0) from = Math.max(size + from, 0);
                    if (to < 0) to = Math.max(size + to, 0);
                    from = Math.min(from, size);
                    to = Math.min(Math.max(to, from), size);
                    return SyncValueCodec.toPlainJs(cx, scopeObj, snapshot.subList(from, to));
                }
            };
            case "join" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    String sep = args.length > 0 && args[0] != Undefined.instance ? ScriptRuntime.toString(cx, args[0]) : ",";
                    return toJoinedString(cx, sep);
                }
            };
            case "toArray", "$toArray", "toJSON" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    return SyncValueCodec.toPlainJs(cx, scopeObj, snapshotList());
                }
            };
            case "toString" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    return toJoinedString(cx, ",");
                }
            };
            case "onChange", "$onChange" -> new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scopeObj, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        throw ScriptRuntime.typeError(cx, "onChange 需要传入回调函数");
                    }
                    Runnable unsub = SyncContainerStore.addListener(side, scope, rootKey, playerId, cb);
                    return new BaseFunction() {
                        @Override
                        public Object call(Context uCx, Scriptable uScope, Scriptable uThis, Object[] uArgs) {
                            unsub.run();
                            return Undefined.instance;
                        }
                    };
                }
            };
            default -> null;
        };
    }

    private String toJoinedString(Context cx, String sep) {
        List<Object> list = backingList();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(sep);
            }
            Object elem = list.get(i);
            if (elem != null) {
                sb.append(ScriptRuntime.toString(cx, elem));
            }
        }
        return sb.toString();
    }
}
