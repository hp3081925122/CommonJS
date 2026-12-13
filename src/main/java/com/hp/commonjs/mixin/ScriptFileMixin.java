package com.hp.commonjs.mixin;

import com.hp.commonjs.header.ScriptHeaderMetadata;
import com.hp.commonjs.header.ScriptHeaderParser;
import dev.latvian.mods.kubejs.script.ScriptFile;
import dev.latvian.mods.kubejs.script.ScriptFileInfo;
import dev.latvian.mods.kubejs.script.ScriptPack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 脚本文件头指令扩展挂钩：
 * 支持 only / exclude / dist / conflicts / requires(!mod) / priority_startup|server|client。
 */
@Mixin(value = ScriptFile.class, remap = false)
public abstract class ScriptFileMixin {
    @Shadow
    @Final
    public ScriptPack pack;

    @Shadow
    public String[] lines;

    @Shadow
    private int priority;

    @Unique
    private ScriptHeaderMetadata commonjs$header = ScriptHeaderMetadata.EMPTY;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void commonjs$parseExtendedHeaders(ScriptPack pack, ScriptFileInfo info, CallbackInfo ci) {
        this.commonjs$header = ScriptHeaderParser.parsePath(info != null ? info.path : null);
        // 直接写入 priority 字段，确保 ScriptFile.compareTo() 排序与 getPriority() 一致生效
        if (this.pack != null && this.pack.manager != null) {
            Integer override = this.commonjs$header.getSidePriority(this.pack.manager.scriptType);
            if (override != null) {
                this.priority = override;
            }
        }
    }

    @Inject(method = "getPriority", at = @At("RETURN"), cancellable = true)
    private void commonjs$applySidePriority(CallbackInfoReturnable<Integer> cir) {
        if (this.pack != null && this.pack.manager != null) {
            Integer override = this.commonjs$header.getSidePriority(this.pack.manager.scriptType);
            if (override != null) {
                cir.setReturnValue(override);
            }
        }
    }

    @Inject(method = "skipLoading", at = @At("HEAD"), cancellable = true)
    private void commonjs$evaluateExtendedSkip(CallbackInfoReturnable<String> cir) {
        if (this.pack != null && this.pack.manager != null) {
            String reason = ScriptHeaderParser.evaluateSkipReason(this.commonjs$header, this.pack.manager.scriptType);
            if (!reason.isEmpty()) {
                cir.setReturnValue(reason);
            }
        }
    }
}
