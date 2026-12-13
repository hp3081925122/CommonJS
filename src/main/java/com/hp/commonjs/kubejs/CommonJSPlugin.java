package com.hp.commonjs.kubejs;

import com.hp.commonjs.CommonJSPaths;
import com.hp.commonjs.config.CommonConfigBinding;
import com.hp.commonjs.net.CommonNetBinding;
import com.hp.commonjs.sync.CommonSyncBinding;
import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.Scriptable;

/**
 * CommonJS 的 KubeJS 6 核心插件入口（1.20.1 Forge）：
 * 在 startup / server / client 三端统一注册 Common、CommonSync、SyncArray/SyncObject 等全局绑定。
 */
public class CommonJSPlugin extends KubeJSPlugin {
    @Override
    public void init() {
        CommonJSPaths.ensureDirectories();
    }

    @Override
    public void registerBindings(BindingsEvent event) {
        ScriptType side = event.getType();
        Context cx = event.manager.context;
        Scriptable scope = event.scope;

        // 环境检测与分端代码块
        event.add("Common", new CommonEnvBinding(side));

        // 托管同步容器与简写构造器
        CommonSyncBinding sync = new CommonSyncBinding(side);
        event.add("CommonSync", sync.buildNamespaceObject(cx, scope));
        event.add("SyncArray", sync.makeFactory(sync::createArray));
        event.add("SyncObject", sync.makeFactory(sync::createObject));
        event.add("SyncValue", sync.makeFactory(sync::createValue));
        event.add("SyncPlayerArray", sync.makeFactory(sync::createPlayerArray));
        event.add("SyncPlayerObject", sync.makeFactory(sync::createPlayerObject));
        event.add("SyncPlayerValue", sync.makeFactory(sync::createPlayerValue));

        // 服务端同步共享配置
        CommonConfigBinding cfg = new CommonConfigBinding(side);
        event.add("CommonConfig", cfg.buildNamespaceObject(cx, scope));

        // 轻量跨端 RPC 通信桥
        CommonNetBinding net = new CommonNetBinding(side);
        event.add("CommonNet", net.buildNamespaceObject(cx, scope));
    }
}
