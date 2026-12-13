package com.hp.commonjs.kubejs;

import dev.latvian.mods.kubejs.script.ScriptType;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.Collection;
import java.util.Locale;

/**
 * 全局绑定 Common：提供当前脚本环境判断、物理端检测与语义化单文件分端代码块执行器。
 * 布尔标识采用 public final 字段暴露，确保 JS 中 Common.isStartup 等直接求值为 boolean 而非方法引用。
 */
public final class CommonEnvBinding {
    private final ScriptType scriptType;

    public final String side;
    public final boolean isStartup;
    public final boolean isServer;
    public final boolean isClient;
    public final boolean isDedicatedServer;
    public final boolean isPhysicalClient;

    public CommonEnvBinding(ScriptType scriptType) {
        this.scriptType = scriptType;
        this.side = scriptType.name;
        this.isStartup = scriptType == ScriptType.STARTUP;
        this.isServer = scriptType == ScriptType.SERVER;
        this.isClient = scriptType == ScriptType.CLIENT;
        this.isDedicatedServer = FMLEnvironment.getDist().isDedicatedServer();
        this.isPhysicalClient = FMLEnvironment.getDist().isClient();
    }

    public void onStartup(Runnable action) {
        if (scriptType == ScriptType.STARTUP) {
            runWithContext("startup", action);
        }
    }

    public void onServer(Runnable action) {
        if (scriptType == ScriptType.SERVER) {
            runWithContext("server", action);
        }
    }

    public void onClient(Runnable action) {
        if (scriptType == ScriptType.CLIENT) {
            runWithContext("client", action);
        }
    }

    public void onDedicatedServer(Runnable action) {
        if (FMLEnvironment.getDist().isDedicatedServer()) {
            runWithContext("dedicated_server", action);
        }
    }

    public void onPhysicalClient(Runnable action) {
        if (FMLEnvironment.getDist().isClient()) {
            runWithContext("physical_client", action);
        }
    }

    /**
     * 按单个端名或端名列表条件执行（例如 Common.onSide(['server', 'client'], () => ...)）。
     */
    public void onSide(Object sideSpec, Runnable action) {
        if (matchesSide(sideSpec)) {
            runWithContext(scriptType.name, action);
        }
    }

    private boolean matchesSide(Object sideSpec) {
        if (sideSpec == null) {
            return false;
        }
        if (sideSpec instanceof CharSequence cs) {
            return matchesSingleSide(cs.toString());
        }
        if (sideSpec instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item != null && matchesSingleSide(item.toString())) {
                    return true;
                }
            }
            return false;
        }
        if (sideSpec instanceof Object[] array) {
            for (Object item : array) {
                if (item != null && matchesSingleSide(item.toString())) {
                    return true;
                }
            }
            return false;
        }
        return matchesSingleSide(sideSpec.toString());
    }

    private boolean matchesSingleSide(String raw) {
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "startup", "startup_scripts", "start" -> scriptType == ScriptType.STARTUP;
            case "server", "server_scripts" -> scriptType == ScriptType.SERVER;
            case "client", "client_scripts" -> scriptType == ScriptType.CLIENT;
            default -> false;
        };
    }

    private void runWithContext(String label, Runnable action) {
        if (action == null) {
            return;
        }
        try {
            action.run();
        } catch (Throwable ex) {
            scriptType.console.error("[CommonJS][common_scripts -> " + label + "] 脚本块执行异常", ex);
            throw ex;
        }
    }
}
