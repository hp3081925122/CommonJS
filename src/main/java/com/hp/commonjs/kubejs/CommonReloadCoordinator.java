package com.hp.commonjs.kubejs;

import com.hp.commonjs.config.CommonConfigManager;
import com.hp.commonjs.net.CommonNetBinding;
import com.hp.commonjs.sync.SyncContainerStore;
import dev.latvian.mods.kubejs.KubeJS;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.kubejs.server.ServerScriptManager;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * 脚本生命周期与重载协调器（1.20.1 KubeJS 6）：
 * 缓存各端活跃 ScriptManager 实例，并在脚本重载前后安全清理旧监听、重载配置与重推同步快照。
 */
public final class CommonReloadCoordinator {
    private static final Map<ScriptType, ScriptManager> ACTIVE_MANAGERS = new EnumMap<>(ScriptType.class);

    private CommonReloadCoordinator() {
    }

    public static synchronized void onBeforeScriptsLoaded(ScriptManager manager) {
        ACTIVE_MANAGERS.put(manager.scriptType, manager);
        SyncContainerStore.clearListenersForSide(manager.scriptType);
        CommonConfigManager.clearListenersForSide(manager.scriptType);
        CommonNetBinding.clearHandlersForSide(manager.scriptType);
    }

    public static synchronized void onAfterScriptsLoaded(ScriptManager manager) {
        ACTIVE_MANAGERS.put(manager.scriptType, manager);
        if (manager.scriptType == ScriptType.SERVER) {
            SyncContainerStore.onServerScriptsReloaded();
            CommonConfigManager.onServerScriptsReloaded();
        }
    }

    public static synchronized @Nullable ScriptManager getScriptManager(ScriptType side) {
        ScriptManager cached = ACTIVE_MANAGERS.get(side);
        if (cached != null) {
            return cached;
        }
        return switch (side) {
            case STARTUP -> KubeJS.getStartupScriptManager();
            case CLIENT -> KubeJS.getClientScriptManager();
            case SERVER -> ServerScriptManager.instance;
        };
    }
}
