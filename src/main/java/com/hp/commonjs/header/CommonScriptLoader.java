package com.hp.commonjs.header;

import com.hp.commonjs.CommonJSPaths;
import dev.latvian.mods.kubejs.script.ScriptFile;
import dev.latvian.mods.kubejs.script.ScriptFileInfo;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptPack;
import dev.latvian.mods.kubejs.script.ScriptPackInfo;

import java.nio.file.Files;

/**
 * kubejs/common_scripts 公共脚本包加载器：
 * 按 order: before（默认）与 order: after 两个阶段分别挂入 ScriptManager.packs，不产生无意义的阶段跳过日志。
 */
public final class CommonScriptLoader {
    public static final String PACK_BEFORE = "common_scripts";
    public static final String PACK_AFTER = "common_scripts_after";

    private CommonScriptLoader() {
    }

    /**
     * 将 kubejs/common_scripts 目录下匹配当前阶段（before/after）的脚本装载为独立 ScriptPack。
     */
    public static void loadCommonPack(ScriptManager manager, boolean afterPhase) {
        CommonJSPaths.ensureDirectories();
        if (!afterPhase) {
            CommonScriptTracker.reset(manager.scriptType);
        }
        if (Files.notExists(CommonJSPaths.COMMON_SCRIPTS)) {
            return;
        }

        String namespace = afterPhase ? PACK_AFTER : PACK_BEFORE;
        ScriptPack pack = new ScriptPack(manager, new ScriptPackInfo(namespace, ""));
        manager.collectScripts(pack, CommonJSPaths.COMMON_SCRIPTS, "");

        for (ScriptFileInfo info : pack.info.scripts) {
            try {
                ScriptHeaderMetadata meta = ScriptHeaderParser.parsePath(info.path);
                // 仅在所属的 before / after 阶段处理，避免另一阶段产生重复日志
                if (meta.isAfterOrder() != afterPhase) {
                    continue;
                }
                ScriptFile file = new ScriptFile(pack, info);
                String skipReason = file.skipLoading();
                if (skipReason.isEmpty()) {
                    pack.scripts.add(file);
                    CommonScriptTracker.record(manager.scriptType, new CommonScriptTracker.ScriptEntry(
                            info.location, afterPhase, file.getPriority(), true, ""
                    ));
                } else {
                    manager.scriptType.console.info("Skipped " + info.location + ": " + skipReason);
                    CommonScriptTracker.record(manager.scriptType, new CommonScriptTracker.ScriptEntry(
                            info.location, afterPhase, file.getPriority(), false, skipReason
                    ));
                }
            } catch (Throwable ex) {
                manager.scriptType.console.error("Failed to pre-load common script " + info.location, ex);
            }
        }

        if (!pack.scripts.isEmpty()) {
            manager.packs.put(pack.info.namespace, pack);
        }
    }
}
