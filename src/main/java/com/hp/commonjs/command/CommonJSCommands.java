package com.hp.commonjs.command;

import com.hp.commonjs.config.CommonConfigManager;
import com.hp.commonjs.header.CommonScriptTracker;
import com.hp.commonjs.kubejs.CommonReloadCoordinator;
import com.hp.commonjs.net.CommonJSNetwork;
import com.hp.commonjs.sync.SyncContainerStore;
import com.hp.commonjs.sync.SyncScope;
import com.hp.commonjs.sync.SyncValueCodec;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;

/**
 * /commonjs 指令注册器：提供 reload（联动重载与重推同步）、dump（检查同步容器状态）与 list（查看公共脚本加载明细）。
 */
public final class CommonJSCommands {
    private CommonJSCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("commonjs")
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("reload")
                        .executes(ctx -> executeReload(ctx.getSource())))
                .then(Commands.literal("dump")
                        .executes(ctx -> executeDump(ctx.getSource(), null))
                        .then(Commands.argument("key", StringArgumentType.string())
                                .executes(ctx -> executeDump(ctx.getSource(), StringArgumentType.getString(ctx, "key")))))
                .then(Commands.literal("list")
                        .executes(ctx -> executeList(ctx.getSource())))
        );
    }

    private static int executeReload(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        CommonConfigManager.reloadAllAndSync(server);

        ScriptManager serverManager = CommonReloadCoordinator.getScriptManager(ScriptType.SERVER);
        if (serverManager != null) {
            serverManager.reload(server.getResourceManager());
        }
        // 同步刷新所有在线玩家的 SyncContainer 与 Config 快照，并通知客户端重载客户端脚本
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            SyncContainerStore.sendFullSyncToPlayer(player);
        }
        CommonJSNetwork.sendReloadClientToAll(server);
        source.sendSuccess(() -> Component.translatable("command.commonjs.reload.success"), true);
        return 1;
    }

    private static int executeDump(CommandSourceStack source, String filterKey) {
        Map<String, SyncContainerStore.ContainerDef> defs = SyncContainerStore.getDefinitionsView();
        if (defs.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.commonjs.dump.empty"), false);
            return 1;
        }
        int matched = 0;
        for (SyncContainerStore.ContainerDef def : defs.values()) {
            if (filterKey != null && !filterKey.isEmpty() && !def.key().equals(filterKey)) {
                continue;
            }
            matched++;
            String valueSummary;
            if (def.scope() == SyncScope.GLOBAL) {
                valueSummary = SyncValueCodec.summarize(SyncContainerStore.getServerGlobalRaw(def.key()));
            } else {
                valueSummary = "per-player";
            }
            source.sendSuccess(() -> Component.translatable(
                    "command.commonjs.dump.entry",
                    def.key(),
                    def.scope().name(),
                    def.kind().name(),
                    String.valueOf(def.options().persist()),
                    valueSummary
            ), false);
        }
        if (matched == 0 && filterKey != null) {
            source.sendFailure(Component.translatable("command.commonjs.dump.not_found", filterKey));
            return 0;
        }
        return matched;
    }

    private static int executeList(CommandSourceStack source) {
        int total = 0;
        for (ScriptType side : ScriptType.VALUES) {
            List<CommonScriptTracker.ScriptEntry> entries = CommonScriptTracker.getEntries(side);
            source.sendSuccess(() -> Component.translatable(
                    "command.commonjs.list.header",
                    side.name,
                    entries.size()
            ), false);
            for (CommonScriptTracker.ScriptEntry entry : entries) {
                total++;
                if (entry.loaded()) {
                    source.sendSuccess(() -> Component.translatable(
                            "command.commonjs.list.loaded",
                            entry.location(),
                            entry.afterOrder() ? "after" : "before",
                            entry.priority()
                    ), false);
                } else {
                    source.sendSuccess(() -> Component.translatable(
                            "command.commonjs.list.skipped",
                            entry.location(),
                            entry.skipReason()
                    ), false);
                }
            }
        }
        return Math.max(1, total);
    }
}
