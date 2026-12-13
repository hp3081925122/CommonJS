package com.hp.commonjs.header;

import com.hp.commonjs.CommonJS;
import dev.latvian.mods.kubejs.script.ScriptType;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 扩展脚本文件头指令解析与加载判定器（1.20.1 Forge）：
 * 在保留 KubeJS 原生指令的同时，支持多值列表、取反模组条件、逻辑端白名单/黑名单、物理端过滤、分端优先级与加载阶段，
 * 并维护线程级加载端栈供 KubeJS 6 的 ScriptFileInfo 识别当前脚本端。
 */
public final class ScriptHeaderParser {
    // 匹配形如 "// only: server, client"、"// requires: !create"、"// priority_server = 20" 的头部注释
    private static final Pattern HEADER_LINE_PATTERN = Pattern.compile("^([a-zA-Z_][a-zA-Z0-9_-]*)\\s*[:=]?\\s*(.+)$");
    private static final Pattern VALUE_SPLITTER = Pattern.compile("[,\\s]+");

    private static final ThreadLocal<Deque<ScriptType>> LOADING_SIDE_STACK = ThreadLocal.withInitial(ArrayDeque::new);

    private ScriptHeaderParser() {
    }

    public static void pushLoadingSide(@Nullable ScriptType side) {
        if (side != null) {
            LOADING_SIDE_STACK.get().push(side);
        }
    }

    public static void popLoadingSide() {
        Deque<ScriptType> stack = LOADING_SIDE_STACK.get();
        if (!stack.isEmpty()) {
            stack.pop();
        }
        if (stack.isEmpty()) {
            LOADING_SIDE_STACK.remove();
        }
    }

    public static @Nullable ScriptType currentLoadingSide() {
        Deque<ScriptType> stack = LOADING_SIDE_STACK.get();
        return stack.isEmpty() ? null : stack.peek();
    }

    /**
     * 直接从磁盘脚本文件顶部读取原始注释行并解析。
     */
    public static ScriptHeaderMetadata parsePath(@Nullable Path path) {
        if (path == null || Files.notExists(path)) {
            return ScriptHeaderMetadata.EMPTY;
        }
        List<String> headerLines = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && trimmed.charAt(0) == '\uFEFF') {
                    trimmed = trimmed.substring(1).trim();
                }
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (!trimmed.startsWith("//")) {
                    break;
                }
                headerLines.add(trimmed);
            }
        } catch (IOException ex) {
            CommonJS.LOGGER.warn("[CommonJS] Failed to read script header lines from {}", path, ex);
            return ScriptHeaderMetadata.EMPTY;
        }
        return parse(headerLines.toArray(new String[0]));
    }

    /**
     * 解析脚本文件顶部的连续注释行；遇到首个非空且非 // 注释的行立即结束扫描。
     */
    public static ScriptHeaderMetadata parse(@Nullable String[] lines) {
        if (lines == null || lines.length == 0) {
            return ScriptHeaderMetadata.EMPTY;
        }

        EnumSet<ScriptType> onlySides = EnumSet.noneOf(ScriptType.class);
        EnumSet<ScriptType> excludedSides = EnumSet.noneOf(ScriptType.class);
        ScriptHeaderMetadata.PhysicalDistFilter distFilter = null;
        Set<String> requiredMods = new LinkedHashSet<>();
        Set<String> conflictMods = new LinkedHashSet<>();
        Map<ScriptType, Integer> sidePriorities = new EnumMap<>(ScriptType.class);
        boolean afterOrder = false;

        for (String rawLine : lines) {
            if (rawLine == null) {
                continue;
            }
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            // 跳过 UTF-8 BOM
            if (!trimmed.isEmpty() && trimmed.charAt(0) == '\uFEFF') {
                trimmed = trimmed.substring(1).trim();
            }
            if (!trimmed.startsWith("//")) {
                break;
            }
            String body = trimmed.substring(2).trim();
            if (body.isEmpty()) {
                continue;
            }
            Matcher matcher = HEADER_LINE_PATTERN.matcher(body);
            if (!matcher.matches()) {
                continue;
            }
            String key = matcher.group(1).toLowerCase(Locale.ROOT);
            String value = matcher.group(2).trim();
            if (value.isEmpty()) {
                continue;
            }

            switch (key) {
                case "only", "sides", "side" -> parseSides(value, onlySides);
                case "exclude", "except", "not" -> parseSides(value, excludedSides);
                case "dist", "physical" -> {
                    ScriptHeaderMetadata.PhysicalDistFilter parsed = parseDist(value);
                    if (parsed != null) {
                        distFilter = parsed;
                    }
                }
                case "conflicts", "conflict", "without" -> parseModList(value, conflictMods, false);
                case "requires", "require" -> parseRequiresList(value, requiredMods, conflictMods);
                case "priority_startup" -> parseInt(value, sidePriorities, ScriptType.STARTUP);
                case "priority_server" -> parseInt(value, sidePriorities, ScriptType.SERVER);
                case "priority_client" -> parseInt(value, sidePriorities, ScriptType.CLIENT);
                case "order" -> {
                    String lower = value.toLowerCase(Locale.ROOT);
                    if ("after".equals(lower)) {
                        afterOrder = true;
                    } else if ("before".equals(lower)) {
                        afterOrder = false;
                    }
                }
                default -> {
                    // 非 CommonJS 扩展指令，交由 KubeJS 原生逻辑处理
                }
            }
        }

        if (onlySides.isEmpty()
                && excludedSides.isEmpty()
                && distFilter == null
                && requiredMods.isEmpty()
                && conflictMods.isEmpty()
                && sidePriorities.isEmpty()
                && !afterOrder) {
            return ScriptHeaderMetadata.EMPTY;
        }

        return new ScriptHeaderMetadata(
                onlySides,
                excludedSides,
                distFilter,
                requiredMods,
                conflictMods,
                sidePriorities,
                afterOrder
        );
    }

    /**
     * 判断在目标脚本端下是否应当跳过该文件；返回空字符串表示允许加载，非空字符串为跳过原因。
     */
    public static String evaluateSkipReason(ScriptHeaderMetadata meta, ScriptType currentSide) {
        if (meta == null || meta == ScriptHeaderMetadata.EMPTY) {
            return "";
        }

        // 1. 脚本端白名单判定
        if (!meta.getOnlySides().isEmpty() && !meta.getOnlySides().contains(currentSide)) {
            return "Only loaded on " + meta.getOnlySides() + " (current: " + currentSide.name + ")";
        }

        // 2. 脚本端黑名单判定
        if (meta.getExcludedSides().contains(currentSide)) {
            return "Excluded on " + currentSide.name;
        }

        // 3. 物理端判定（区分客户端/单人集成服与专用服务端）
        if (meta.getDistFilter() != null) {
            boolean isClientDist = FMLEnvironment.dist.isClient();
            if (meta.getDistFilter() == ScriptHeaderMetadata.PhysicalDistFilter.CLIENT && !isClientDist) {
                return "Physical client only";
            }
            if (meta.getDistFilter() == ScriptHeaderMetadata.PhysicalDistFilter.DEDICATED_SERVER && isClientDist) {
                return "Dedicated server only";
            }
        }

        // 4. 扩展多值前置模组判定（含逗号列表或与 ! 混写）
        ModList modList = ModList.get();
        if (modList != null) {
            for (String modId : meta.getRequiredMods()) {
                if ("client".equals(modId)) {
                    if (!FMLEnvironment.dist.isClient()) {
                        return "Client only";
                    }
                    continue;
                }
                if (!modList.isLoaded(modId)) {
                    return "Missing required mod: " + modId;
                }
            }
            // 5. 反向模组依赖判定（某模组未安装时才加载）
            for (String modId : meta.getConflictMods()) {
                if (modList.isLoaded(modId)) {
                    return "Conflicting mod loaded: " + modId;
                }
            }
        }

        return "";
    }

    private static void parseSides(String value, EnumSet<ScriptType> target) {
        for (String token : VALUE_SPLITTER.split(value)) {
            if (token.isEmpty()) {
                continue;
            }
            switch (token.toLowerCase(Locale.ROOT)) {
                case "startup", "startup_scripts", "start" -> target.add(ScriptType.STARTUP);
                case "server", "server_scripts" -> target.add(ScriptType.SERVER);
                case "client", "client_scripts" -> target.add(ScriptType.CLIENT);
                default -> CommonJS.LOGGER.warn("[CommonJS] Unknown script side in header directive: {}", token);
            }
        }
    }

    private static @Nullable ScriptHeaderMetadata.PhysicalDistFilter parseDist(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "client", "physical_client" -> ScriptHeaderMetadata.PhysicalDistFilter.CLIENT;
            case "dedicated_server", "dedicated", "server", "physical_server" -> ScriptHeaderMetadata.PhysicalDistFilter.DEDICATED_SERVER;
            default -> {
                CommonJS.LOGGER.warn("[CommonJS] Unknown physical dist in header directive: {}", value);
                yield null;
            }
        };
    }

    private static void parseModList(String value, Set<String> target, boolean allowBangPrefix) {
        for (String token : VALUE_SPLITTER.split(value)) {
            if (token.isEmpty()) {
                continue;
            }
            String clean = token.trim();
            if (allowBangPrefix && clean.startsWith("!")) {
                clean = clean.substring(1).trim();
            }
            if (!clean.isEmpty()) {
                target.add(clean);
            }
        }
    }

    private static void parseRequiresList(String value, Set<String> requiredMods, Set<String> conflictMods) {
        // 若为单个不含 ! 且不含分隔符的单词，仍交给 KubeJS 原生 requires 处理；否则由 CommonJS 接管多值与 ! 取反
        boolean isMultiOrNegated = value.contains(",") || value.contains(" ") || value.contains("!");
        if (!isMultiOrNegated) {
            return;
        }
        for (String token : VALUE_SPLITTER.split(value)) {
            if (token.isEmpty()) {
                continue;
            }
            if (token.startsWith("!")) {
                String modId = token.substring(1).trim();
                if (!modId.isEmpty()) {
                    conflictMods.add(modId);
                }
            } else {
                requiredMods.add(token.trim());
            }
        }
    }

    private static void parseInt(String value, Map<ScriptType, Integer> map, ScriptType side) {
        try {
            map.put(side, Integer.parseInt(value.trim()));
        } catch (NumberFormatException ex) {
            CommonJS.LOGGER.warn("[CommonJS] Invalid priority integer '{}' for side {}", value, side.name);
        }
    }
}
