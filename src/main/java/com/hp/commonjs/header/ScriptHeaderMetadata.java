package com.hp.commonjs.header;

import dev.latvian.mods.kubejs.script.ScriptType;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 扩展文件头指令解析结果：
 * 支持 only / exclude / dist / conflicts / requires(!mod) / priority_<side> / order。
 */
public final class ScriptHeaderMetadata {
    public static final ScriptHeaderMetadata EMPTY = new ScriptHeaderMetadata(
            EnumSet.noneOf(ScriptType.class),
            EnumSet.noneOf(ScriptType.class),
            null,
            Collections.emptySet(),
            Collections.emptySet(),
            new EnumMap<>(ScriptType.class),
            false
    );

    public enum PhysicalDistFilter {
        CLIENT,
        DEDICATED_SERVER
    }

    private final Set<ScriptType> onlySides;
    private final Set<ScriptType> excludedSides;
    private final @Nullable PhysicalDistFilter distFilter;
    private final Set<String> requiredMods;
    private final Set<String> conflictMods;
    private final Map<ScriptType, Integer> sidePriorities;
    private final boolean afterOrder;

    public ScriptHeaderMetadata(
            Set<ScriptType> onlySides,
            Set<ScriptType> excludedSides,
            @Nullable PhysicalDistFilter distFilter,
            Set<String> requiredMods,
            Set<String> conflictMods,
            Map<ScriptType, Integer> sidePriorities,
            boolean afterOrder
    ) {
        this.onlySides = onlySides.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(EnumSet.copyOf(onlySides));
        this.excludedSides = excludedSides.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(EnumSet.copyOf(excludedSides));
        this.distFilter = distFilter;
        this.requiredMods = requiredMods.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(new LinkedHashSet<>(requiredMods));
        this.conflictMods = conflictMods.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(new LinkedHashSet<>(conflictMods));
        this.sidePriorities = sidePriorities.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(new EnumMap<>(sidePriorities));
        this.afterOrder = afterOrder;
    }

    public Set<ScriptType> getOnlySides() {
        return onlySides;
    }

    public Set<ScriptType> getExcludedSides() {
        return excludedSides;
    }

    public @Nullable PhysicalDistFilter getDistFilter() {
        return distFilter;
    }

    public Set<String> getRequiredMods() {
        return requiredMods;
    }

    public Set<String> getConflictMods() {
        return conflictMods;
    }

    public @Nullable Integer getSidePriority(ScriptType type) {
        return sidePriorities.get(type);
    }

    public boolean isAfterOrder() {
        return afterOrder;
    }
}
