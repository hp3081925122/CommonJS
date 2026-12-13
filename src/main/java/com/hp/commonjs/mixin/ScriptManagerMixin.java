package com.hp.commonjs.mixin;

import com.hp.commonjs.header.CommonScriptLoader;
import dev.latvian.mods.kubejs.script.ScriptManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 脚本管理器挂钩：在原生目录加载前装载 common_scripts (before)，在原生目录加载后装载 common_scripts (after)。
 */
@Mixin(value = ScriptManager.class, remap = false)
public abstract class ScriptManagerMixin {
    @Inject(method = "loadFromDirectory", at = @At("HEAD"))
    private void commonjs$loadBeforeNativeScripts(CallbackInfo ci) {
        CommonScriptLoader.loadCommonPack((ScriptManager) (Object) this, false);
    }

    @Inject(method = "loadFromDirectory", at = @At("TAIL"))
    private void commonjs$loadAfterNativeScripts(CallbackInfo ci) {
        CommonScriptLoader.loadCommonPack((ScriptManager) (Object) this, true);
    }
}
