package com.hp.commonjs.kubejs;

import com.hp.commonjs.CommonJSPaths;
import com.hp.commonjs.config.CommonConfigBinding;
import com.hp.commonjs.net.CommonNetBinding;
import com.hp.commonjs.sync.CommonSyncBinding;
import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.Scriptable;

/**
 * CommonJS 的 KubeJS 7 核心插件入口：
 * 在 startup / server / client 三端统一注册 Common、CommonSync、SyncArray/SyncObject 等全局绑定，并挂接重载生命周期。
 */
public class CommonJSPlugin implements KubeJSPlugin {
    @Override
    public void init() {
        CommonJSPaths.ensureDirectories();
    }

    @Override
    public void registerBindings(BindingRegistry bindings) {
        ScriptType side = bindings.type();
        Context cx = bindings.context();
        Scriptable scope = bindings.scope();

        // 环境检测与分端代码块
        bindings.add("Common", new CommonEnvBinding(side));

        // 托管同步容器与简写构造器
        CommonSyncBinding sync = new CommonSyncBinding(side);
        bindings.add("CommonSync", sync.buildNamespaceObject(cx, scope));
        bindings.add("SyncArray", sync.makeFactory(sync::createArray));
        bindings.add("SyncObject", sync.makeFactory(sync::createObject));
        bindings.add("SyncValue", sync.makeFactory(sync::createValue));
        bindings.add("SyncPlayerArray", sync.makeFactory(sync::createPlayerArray));
        bindings.add("SyncPlayerObject", sync.makeFactory(sync::createPlayerObject));
        bindings.add("SyncPlayerValue", sync.makeFactory(sync::createPlayerValue));

        // 服务端同步共享配置
        CommonConfigBinding cfg = new CommonConfigBinding(side);
        bindings.add("CommonConfig", cfg.buildNamespaceObject(cx, scope));

        // 轻量跨端 RPC 通信桥
        CommonNetBinding net = new CommonNetBinding(side);
        bindings.add("CommonNet", net.buildNamespaceObject(cx, scope));
    }

    @Override
    public void beforeScriptsLoaded(ScriptManager manager) {
        CommonReloadCoordinator.onBeforeScriptsLoaded(manager);
    }

    @Override
    public void afterScriptsLoaded(ScriptManager manager) {
        CommonReloadCoordinator.onAfterScriptsLoaded(manager);
    }
}
