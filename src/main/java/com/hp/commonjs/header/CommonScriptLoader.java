package com.hp.commonjs.header;

import com.hp.commonjs.CommonJSPaths;
import dev.latvian.mods.kubejs.KubeJS;
import dev.latvian.mods.kubejs.script.ScriptFile;
import dev.latvian.mods.kubejs.script.ScriptFileInfo;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptPack;
import dev.latvian.mods.kubejs.script.ScriptPackInfo;
import dev.latvian.mods.kubejs.script.ScriptSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * kubejs/common_scripts 公共脚本包加载器（1.20.1 KubeJS 6）：
 * 按 order: before（默认）与 order: after 两个阶段分别挂入 ScriptManager.packs，并在装载完毕后按分端优先级排序。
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
        KubeJS.loadScripts(pack, CommonJSPaths.COMMON_SCRIPTS, "");

        ScriptSource source = info -> Files.readAllLines(CommonJSPaths.COMMON_SCRIPTS.resolve(info.file), StandardCharsets.UTF_8);

        ScriptHeaderParser.pushLoadingSide(manager.scriptType);
        try {
            for (ScriptFileInfo info : pack.info.scripts) {
                try {
                    Path scriptPath = CommonJSPaths.COMMON_SCRIPTS.resolve(info.file);
                    ScriptHeaderMetadata meta = ScriptHeaderParser.parsePath(scriptPath);
                    // 仅在所属的 before / after 阶段处理，避免另一阶段产生重复日志
                    if (meta.isAfterOrder() != afterPhase) {
                        continue;
                    }
                    info.preload(source);
                    String skipReason = info.skipLoading();
                    if (skipReason.isEmpty()) {
                        pack.scripts.add(new ScriptFile(pack, info, source));
                        CommonScriptTracker.record(manager.scriptType, new CommonScriptTracker.ScriptEntry(
                                info.location, afterPhase, info.getPriority(), true, ""
                        ));
                    } else {
                        manager.scriptType.console.info("Skipped " + info.location + ": " + skipReason);
                        CommonScriptTracker.record(manager.scriptType, new CommonScriptTracker.ScriptEntry(
                                info.location, afterPhase, info.getPriority(), false, skipReason
                        ));
                    }
                } catch (Throwable ex) {
                    manager.scriptType.console.error("Failed to pre-load common script " + info.location, ex);
                }
            }
        } finally {
            ScriptHeaderParser.popLoadingSide();
        }

        if (!pack.scripts.isEmpty()) {
            // KubeJS 6 在 loadFromDirectory 阶段排序，此处必须主动按优先级降序排序
            pack.scripts.sort(null);
            manager.packs.put(pack.info.namespace, pack);
        }
    }
}
