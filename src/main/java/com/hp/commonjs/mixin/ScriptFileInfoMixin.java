package com.hp.commonjs.mixin;

import com.hp.commonjs.CommonJS;
import com.hp.commonjs.header.ScriptHeaderMetadata;
import com.hp.commonjs.header.ScriptHeaderParser;
import dev.latvian.mods.kubejs.script.ScriptFileInfo;
import dev.latvian.mods.kubejs.script.ScriptSource;
import dev.latvian.mods.kubejs.script.ScriptType;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * 脚本文件信息头部指令扩展挂钩（1.20.1 KubeJS 6）：
 * 在 ScriptFileInfo.preload 清空 // 注释行前读取原始源码，支持 only / exclude / dist / conflicts /
 * requires(!mod 或多值列表) / priority_startup|server|client。
 */
@Mixin(value = ScriptFileInfo.class, remap = false)
public abstract class ScriptFileInfoMixin {
    @Shadow
    private int priority;

    @Unique
    private ScriptHeaderMetadata commonjs$header = ScriptHeaderMetadata.EMPTY;

    @Unique
    private @Nullable ScriptType commonjs$side;

    @Inject(method = "preload", at = @At("HEAD"))
    private void commonjs$parseRawHeadersBeforePreload(ScriptSource source, CallbackInfo ci) {
        this.commonjs$side = ScriptHeaderParser.currentLoadingSide();
        this.commonjs$header = ScriptHeaderMetadata.EMPTY;
        if (source == null) {
            return;
        }
        try {
            List<String> rawLines = source.readSource((ScriptFileInfo) (Object) this);
            if (rawLines != null && !rawLines.isEmpty()) {
                this.commonjs$header = ScriptHeaderParser.parse(rawLines.toArray(new String[0]));
            }
        } catch (Throwable ex) {
            CommonJS.LOGGER.warn("[CommonJS] Failed to pre-parse extended headers for script", ex);
        }
    }

    @Inject(method = "preload", at = @At("TAIL"))
    private void commonjs$applySidePriorityAfterPreload(ScriptSource source, CallbackInfo ci) {
        ScriptType side = this.commonjs$side != null ? this.commonjs$side : ScriptHeaderParser.currentLoadingSide();
        if (side != null) {
            Integer override = this.commonjs$header.getSidePriority(side);
            if (override != null) {
                this.priority = override;
            }
        }
    }

    @Inject(method = "getPriority", at = @At("RETURN"), cancellable = true)
    private void commonjs$returnSidePriority(CallbackInfoReturnable<Integer> cir) {
        ScriptType side = this.commonjs$side != null ? this.commonjs$side : ScriptHeaderParser.currentLoadingSide();
        if (side != null) {
            Integer override = this.commonjs$header.getSidePriority(side);
            if (override != null) {
                cir.setReturnValue(override);
            }
        }
    }

    @Inject(method = "skipLoading", at = @At("HEAD"), cancellable = true)
    private void commonjs$evaluateExtendedSkip(CallbackInfoReturnable<String> cir) {
        ScriptType side = this.commonjs$side != null ? this.commonjs$side : ScriptHeaderParser.currentLoadingSide();
        if (side != null) {
            String reason = ScriptHeaderParser.evaluateSkipReason(this.commonjs$header, side);
            if (!reason.isEmpty()) {
                cir.setReturnValue(reason);
            }
        }
    }
}
