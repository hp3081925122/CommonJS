package com.hp.commonjs.sync;

import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Callable;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.Undefined;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CommonSync 命名空间与全局构造工厂：
 * 暴露 CommonSync.array/object/value/playerArray/playerObject/playerValue 以及
 * SyncArray/SyncObject/SyncValue/SyncPlayerArray/SyncPlayerObject/SyncPlayerValue 简写构造器。
 */
public final class CommonSyncBinding {
    private final ScriptType side;

    public CommonSyncBinding(ScriptType side) {
        this.side = side;
    }

    public SyncedArrayJS createArray(Context cx, Scriptable scope, Object[] args) {
        String key = requireKey(cx, args);
        Object initial = args.length >= 2 && args[1] != Undefined.instance
                ? SyncValueCodec.normalizeFromJs(cx, args[1])
                : new ArrayList<>();
        if (!(initial instanceof List<?>)) {
            throw ScriptRuntime.typeError(cx, "SyncArray('" + key + "') 初始值必须是数组");
        }
        SyncOptions options = args.length >= 3 ? SyncOptions.parse(cx, args[2]) : SyncOptions.DEFAULT;
        SyncContainerStore.registerDefinition(side, key, SyncScope.GLOBAL, SyncKind.ARRAY, initial, options);
        SyncedArrayJS handle = new SyncedArrayJS(side, SyncScope.GLOBAL, key, null);
        handle.setParentScope(scope);
        return handle;
    }

    public SyncedObjectJS createObject(Context cx, Scriptable scope, Object[] args) {
        String key = requireKey(cx, args);
        Object initial = args.length >= 2 && args[1] != Undefined.instance
                ? SyncValueCodec.normalizeFromJs(cx, args[1])
                : new LinkedHashMap<>();
        if (!(initial instanceof Map<?, ?>)) {
            throw ScriptRuntime.typeError(cx, "SyncObject('" + key + "') 初始值必须是对象");
        }
        SyncOptions options = args.length >= 3 ? SyncOptions.parse(cx, args[2]) : SyncOptions.DEFAULT;
        SyncContainerStore.registerDefinition(side, key, SyncScope.GLOBAL, SyncKind.OBJECT, initial, options);
        SyncedObjectJS handle = new SyncedObjectJS(side, SyncScope.GLOBAL, key, null);
        handle.setParentScope(scope);
        return handle;
    }

    public SyncedValueJS createValue(Context cx, Scriptable scope, Object[] args) {
        String key = requireKey(cx, args);
        Object initial = args.length >= 2 && args[1] != Undefined.instance
                ? SyncValueCodec.normalizeFromJs(cx, args[1])
                : null;
        SyncOptions options = args.length >= 3 ? SyncOptions.parse(cx, args[2]) : SyncOptions.DEFAULT;
        SyncContainerStore.registerDefinition(side, key, SyncScope.GLOBAL, SyncKind.VALUE, initial, options);
        SyncedValueJS handle = new SyncedValueJS(side, SyncScope.GLOBAL, key, null);
        handle.setParentScope(scope);
        return handle;
    }

    public PlayerSyncHandleJS createPlayerArray(Context cx, Scriptable scope, Object[] args) {
        String key = requireKey(cx, args);
        Object initial = args.length >= 2 && args[1] != Undefined.instance
                ? SyncValueCodec.normalizeFromJs(cx, args[1])
                : new ArrayList<>();
        if (!(initial instanceof List<?>)) {
            throw ScriptRuntime.typeError(cx, "SyncPlayerArray('" + key + "') 初始值必须是数组");
        }
        SyncOptions options = args.length >= 3 ? SyncOptions.parse(cx, args[2]) : SyncOptions.DEFAULT;
        SyncContainerStore.registerDefinition(side, key, SyncScope.PLAYER, SyncKind.ARRAY, initial, options);
        PlayerSyncHandleJS handle = new PlayerSyncHandleJS(side, key, SyncKind.ARRAY);
        handle.setParentScope(scope);
        return handle;
    }

    public PlayerSyncHandleJS createPlayerObject(Context cx, Scriptable scope, Object[] args) {
        String key = requireKey(cx, args);
        Object initial = args.length >= 2 && args[1] != Undefined.instance
                ? SyncValueCodec.normalizeFromJs(cx, args[1])
                : new LinkedHashMap<>();
        if (!(initial instanceof Map<?, ?>)) {
            throw ScriptRuntime.typeError(cx, "SyncPlayerObject('" + key + "') 初始值必须是对象");
        }
        SyncOptions options = args.length >= 3 ? SyncOptions.parse(cx, args[2]) : SyncOptions.DEFAULT;
        SyncContainerStore.registerDefinition(side, key, SyncScope.PLAYER, SyncKind.OBJECT, initial, options);
        PlayerSyncHandleJS handle = new PlayerSyncHandleJS(side, key, SyncKind.OBJECT);
        handle.setParentScope(scope);
        return handle;
    }

    public PlayerSyncHandleJS createPlayerValue(Context cx, Scriptable scope, Object[] args) {
        String key = requireKey(cx, args);
        Object initial = args.length >= 2 && args[1] != Undefined.instance
                ? SyncValueCodec.normalizeFromJs(cx, args[1])
                : null;
        SyncOptions options = args.length >= 3 ? SyncOptions.parse(cx, args[2]) : SyncOptions.DEFAULT;
        SyncContainerStore.registerDefinition(side, key, SyncScope.PLAYER, SyncKind.VALUE, initial, options);
        PlayerSyncHandleJS handle = new PlayerSyncHandleJS(side, key, SyncKind.VALUE);
        handle.setParentScope(scope);
        return handle;
    }

    private static String requireKey(Context cx, Object[] args) {
        if (args.length == 0 || args[0] == null || args[0] == Undefined.instance) {
            throw ScriptRuntime.typeError(cx, "同步容器必须传入非空字符串 key");
        }
        String key = ScriptRuntime.toString(cx, args[0]).trim();
        SyncContainerStore.validateKey(key);
        return key;
    }

    /**
     * 构造支持直接调用与 new 调用的全局函数绑定（如 SyncArray(...) / new SyncArray(...)）。
     */
    public BaseFunction makeFactory(FactoryInvoker invoker) {
        return new BaseFunction() {
            @Override
            public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                return invoker.invoke(cx, scope, args);
            }

            @Override
            public Scriptable construct(Context cx, Scriptable scope, Object[] args) {
                return (Scriptable) invoker.invoke(cx, scope, args);
            }
        };
    }

    @FunctionalInterface
    public interface FactoryInvoker {
        Object invoke(Context cx, Scriptable scope, Object[] args);
    }

    /**
     * 构造完整的 CommonSync 命名空间 JS 对象，包含无 $ 前缀函数式辅助方法避免与数据键冲突。
     */
    public Scriptable buildNamespaceObject(Context cx, Scriptable scope) {
        Scriptable ns = cx.newObject(scope);
        BaseFunction arrayFn = makeFactory(this::createArray);
        BaseFunction objectFn = makeFactory(this::createObject);
        BaseFunction valueFn = makeFactory(this::createValue);
        BaseFunction pArrayFn = makeFactory(this::createPlayerArray);
        BaseFunction pObjectFn = makeFactory(this::createPlayerObject);
        BaseFunction pValueFn = makeFactory(this::createPlayerValue);

        ns.put(cx, "array", ns, arrayFn);
        ns.put(cx, "list", ns, arrayFn);
        ns.put(cx, "object", ns, objectFn);
        ns.put(cx, "map", ns, objectFn);
        ns.put(cx, "value", ns, valueFn);
        ns.put(cx, "playerArray", ns, pArrayFn);
        ns.put(cx, "playerList", ns, pArrayFn);
        ns.put(cx, "playerObject", ns, pObjectFn);
        ns.put(cx, "playerMap", ns, pObjectFn);
        ns.put(cx, "playerValue", ns, pValueFn);

        ns.put(cx, "onChange", ns, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (args.length < 2 || !(args[1] instanceof Callable cb)) {
                    throw ScriptRuntime.typeError(callCx, "CommonSync.onChange(target, callback) 参数不足");
                }
                if (args[0] instanceof SyncedObjectJS so) {
                    Runnable unsub = SyncContainerStore.addListener(so.getSide(), so.getScope(), so.getRootKey(), so.getPlayerId(), cb);
                    return wrapUnsub(unsub);
                }
                if (args[0] instanceof Scriptable s) {
                    Object fn = s.get(callCx, "onChange", s);
                    if (fn instanceof Callable onChangeFn) {
                        return onChangeFn.call(callCx, callScope, s, new Object[]{cb});
                    }
                    Object fn2 = s.get(callCx, "$onChange", s);
                    if (fn2 instanceof Callable onChangeFn2) {
                        return onChangeFn2.call(callCx, callScope, s, new Object[]{cb});
                    }
                }
                throw ScriptRuntime.typeError(callCx, "CommonSync.onChange 的第一个参数必须是同步容器");
            }
        });

        ns.put(cx, "assign", ns, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (args.length < 2 || !(args[0] instanceof SyncedObjectJS so)) {
                    throw ScriptRuntime.typeError(callCx, "CommonSync.assign(syncObject, patch) 需要 SyncObject 与补丁对象");
                }
                so.assignFromJs(callCx, args[1]);
                return so;
            }
        });

        ns.put(cx, "replace", ns, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (args.length < 2) {
                    throw ScriptRuntime.typeError(callCx, "CommonSync.replace(target, value) 需要 2 个参数");
                }
                if (args[0] instanceof SyncedObjectJS so) {
                    so.replaceFromJs(callCx, args[1]);
                    return so;
                }
                if (args[0] instanceof SyncedArrayJS sa) {
                    Object fn = sa.get(callCx, "replaceAll", sa);
                    if (fn instanceof Callable c) {
                        return c.call(callCx, callScope, sa, new Object[]{args[1]});
                    }
                }
                throw ScriptRuntime.typeError(callCx, "CommonSync.replace 仅支持 SyncArray 或 SyncObject");
            }
        });

        ns.put(cx, "clear", ns, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (args.length == 0) {
                    return Undefined.instance;
                }
                if (args[0] instanceof SyncedObjectJS so) {
                    so.clearAll(callCx);
                    return so;
                }
                if (args[0] instanceof SyncedArrayJS sa) {
                    Object fn = sa.get(callCx, "clear", sa);
                    if (fn instanceof Callable c) {
                        return c.call(callCx, callScope, sa, new Object[0]);
                    }
                }
                throw ScriptRuntime.typeError(callCx, "CommonSync.clear 仅支持 SyncArray 或 SyncObject");
            }
        });

        return ns;
    }

    private static BaseFunction wrapUnsub(Runnable unsub) {
        return new BaseFunction() {
            @Override
            public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                unsub.run();
                return Undefined.instance;
            }
        };
    }
}
