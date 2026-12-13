package com.hp.commonjs.config;

import com.hp.commonjs.sync.SyncValueCodec;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Callable;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.ScriptableObject;
import dev.latvian.mods.rhino.Undefined;
import dev.latvian.mods.rhino.util.DefaultValueTypeHint;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 共享配置 JS 视图（只读）：
 * 始终实时读取服务端/客户端镜像中的最新配置，支持 $onChange / $reload / $toObject / $name / $path。
 */
public final class SyncedConfigJS extends ScriptableObject {
    private final ScriptType side;
    private final String name;

    public SyncedConfigJS(ScriptType side, String name) {
        this.side = side;
        this.name = name;
    }

    @Override
    public String getClassName() {
        return "CommonConfigView";
    }

    public Map<String, Object> snapshotMap() {
        return new LinkedHashMap<>(CommonConfigManager.getValues(side, name));
    }

    @Override
    public boolean has(Context cx, String prop, Scriptable start) {
        return CommonConfigManager.getValues(side, name).containsKey(prop);
    }

    @Override
    public Object get(Context cx, String prop, Scriptable start) {
        Map<String, Object> values = CommonConfigManager.getValues(side, name);
        if (values.containsKey(prop)) {
            return SyncValueCodec.toPlainJs(cx, start, values.get(prop));
        }
        return switch (prop) {
            case "$name" -> name;
            case "$path" -> {
                CommonConfigManager.ConfigDef def = CommonConfigManager.getDefinition(name);
                yield def == null ? "" : def.filePath().toString();
            }
            case "$toObject", "toJSON" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    return SyncValueCodec.toPlainJs(callCx, callScope, snapshotMap());
                }
            };
            case "$reload" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    if (side == ScriptType.CLIENT) {
                        throw ScriptRuntime.typeError(callCx, "客户端不能直接重载服务端共享配置，请在服务端执行 $reload 或使用 /commonjs reload");
                    }
                    CommonConfigManager.reloadOne(name);
                    return SyncedConfigJS.this;
                }
            };
            case "$onChange" -> new BaseFunction() {
                @Override
                public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                    if (args.length == 0 || !(args[0] instanceof Callable cb)) {
                        throw ScriptRuntime.typeError(callCx, "$onChange 需要传入回调函数");
                    }
                    Runnable unsub = CommonConfigManager.addListener(side, name, cb);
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
                    return "[CommonConfig " + name + " " + SyncValueCodec.summarize(values) + "]";
                }
            };
            default -> NOT_FOUND;
        };
    }

    @Override
    public void put(Context cx, String prop, Scriptable start, Object value) {
        throw ScriptRuntime.typeError(cx, "共享配置 '" + name + "' 为只读视图，请编辑 config/commonjs/" + name + ".json 并执行重载");
    }

    @Override
    public Object[] getIds(Context cx) {
        return CommonConfigManager.getValues(side, name).keySet().toArray();
    }

    @Override
    public Object getDefaultValue(Context cx, DefaultValueTypeHint typeHint) {
        return "[CommonConfig " + name + "]";
    }
}
