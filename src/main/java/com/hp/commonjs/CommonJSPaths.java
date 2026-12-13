package com.hp.commonjs;

import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * CommonJS 路径常量与目录初始化工具：
 * 使用 Forge 的 FMLPaths 解析 kubejs/common_scripts 与 config/commonjs 目录，
 * 避免在并行模组构造阶段早于 KubeJS 初始化访问 KubeJS.getGameDirectory() 导致空指针，并在配置读写时提供路径穿越防护。
 */
public final class CommonJSPaths {
    public static final Path COMMON_SCRIPTS = FMLPaths.GAMEDIR.get().resolve("kubejs").resolve("common_scripts");
    public static final Path CONFIG_DIR = FMLPaths.CONFIGDIR.get().resolve("commonjs");

    private CommonJSPaths() {
    }

    /**
     * 确保公共脚本目录与配置目录已存在。
     */
    public static void ensureDirectories() {
        createDirQuietly(COMMON_SCRIPTS);
        createDirQuietly(CONFIG_DIR);
    }

    private static void createDirQuietly(Path dir) {
        if (Files.notExists(dir)) {
            try {
                Files.createDirectories(dir);
            } catch (IOException ex) {
                CommonJS.LOGGER.error("[CommonJS] Failed to create directory: {}", dir, ex);
            }
        }
    }

    /**
     * 安全解析 config/commonjs 下的配置文件路径，拦截目录穿越字符。
     */
    public static Path resolveConfigFile(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new IllegalArgumentException("配置名称不能为空");
        }
        String clean = rawName.trim();
        if (clean.endsWith(".json")) {
            clean = clean.substring(0, clean.length() - 5);
        }
        if (!clean.matches("[a-zA-Z0-9_\\-/]+") || clean.contains("..")) {
            throw new IllegalArgumentException("非法的配置名称（仅允许字母、数字、下划线、短横线与子目录）: " + rawName);
        }
        Path root = CONFIG_DIR.toAbsolutePath().normalize();
        Path resolved = root.resolve(clean + ".json").normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("配置路径越界: " + rawName);
        }
        return resolved;
    }
}
