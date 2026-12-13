package com.hp.commonjs.config;

import com.hp.commonjs.sync.SyncContainerStore;
import com.hp.commonjs.sync.SyncValueCodec;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.Undefined;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全局绑定 CommonConfig：提供 define(name, defaults)、get(name) 与 reloadAll()。
 */
public final class CommonConfigBinding {
    private final ScriptType side;

    public CommonConfigBinding(ScriptType side) {
        this.side = side;
    }

    @SuppressWarnings("unchecked")
    public Scriptable buildNamespaceObject(Context cx, Scriptable scope) {
        Scriptable ns = cx.newObject(scope);

        ns.put(cx, "define", ns, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (args.length < 2 || args[0] == null || args[0] == Undefined.INSTANCE) {
                    throw ScriptRuntime.typeError(callCx, "CommonConfig.define(name, defaults) 需要配置名称与默认对象");
                }
                String name = callCx.toString(args[0]).trim();
                Object normalized = SyncValueCodec.normalizeFromJs(callCx, args[1]);
                if (!(normalized instanceof Map<?, ?> defMap)) {
                    throw ScriptRuntime.typeError(callCx, "CommonConfig.define 的默认值必须是普通对象");
                }
                try {
                    CommonConfigManager.define(side, name, (Map<String, Object>) defMap);
                } catch (IllegalArgumentException ex) {
                    throw ScriptRuntime.typeError(callCx, ex.getMessage());
                }
                SyncedConfigJS view = new SyncedConfigJS(side, name);
                view.setParentScope(callScope);
                return view;
            }
        });

        ns.put(cx, "get", ns, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (args.length == 0 || args[0] == null || args[0] == Undefined.INSTANCE) {
                    throw ScriptRuntime.typeError(callCx, "CommonConfig.get(name) 缺少配置名称");
                }
                String name = callCx.toString(args[0]).trim();
                SyncedConfigJS view = new SyncedConfigJS(side, name);
                view.setParentScope(callScope);
                return view;
            }
        });

        ns.put(cx, "reloadAll", ns, new BaseFunction() {
            @Override
            public Object call(Context callCx, Scriptable callScope, Scriptable thisObj, Object[] args) {
                if (side == ScriptType.CLIENT) {
                    throw ScriptRuntime.typeError(callCx, "客户端不能直接重载服务端共享配置，请使用 /commonjs reload");
                }
                CommonConfigManager.reloadAllAndSync(SyncContainerStore.getActiveServer());
                return Undefined.INSTANCE;
            }
        });

        return ns;
    }
}
