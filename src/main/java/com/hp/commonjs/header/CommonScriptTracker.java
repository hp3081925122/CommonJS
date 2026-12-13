package com.hp.commonjs.header;

import dev.latvian.mods.kubejs.script.ScriptType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 公共脚本加载追踪表：记录每次重载各脚本端从 common_scripts 实际加载与跳过的脚本及原因，供 /commonjs list 查询。
 */
public final class CommonScriptTracker {
    public record ScriptEntry(String location, boolean afterOrder, int priority, boolean loaded, String skipReason) {
    }

    private static final Map<ScriptType, List<ScriptEntry>> ENTRIES = new EnumMap<>(ScriptType.class);

    static {
        for (ScriptType type : ScriptType.VALUES) {
            ENTRIES.put(type, new ArrayList<>());
        }
    }

    private CommonScriptTracker() {
    }

    public static synchronized void reset(ScriptType type) {
        ENTRIES.computeIfAbsent(type, k -> new ArrayList<>()).clear();
    }

    public static synchronized void record(ScriptType type, ScriptEntry entry) {
        ENTRIES.computeIfAbsent(type, k -> new ArrayList<>()).add(entry);
    }

    public static synchronized List<ScriptEntry> getEntries(ScriptType type) {
        List<ScriptEntry> list = ENTRIES.get(type);
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }
        return List.copyOf(list);
    }
}
