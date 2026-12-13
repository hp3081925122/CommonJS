package com.hp.commonjs.mixin;

import com.hp.commonjs.header.CommonScriptLoader;
import com.hp.commonjs.header.ScriptHeaderParser;
import com.hp.commonjs.kubejs.CommonReloadCoordinator;
import dev.latvian.mods.kubejs.script.ScriptFileInfo;
import dev.latvian.mods.kubejs.script.ScriptManager;
import dev.latvian.mods.kubejs.script.ScriptPack;
import dev.latvian.mods.kubejs.script.ScriptSource;
import dev.latvian.mods.kubejs.script.ScriptType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 脚本管理器挂钩（1.20.1 KubeJS 6）：
 * 1. 在原生目录加载前/后分别装载 common_scripts (before / after)；
 * 2. 在原生脚本加载时压入当前 ScriptType 供 ScriptFileInfoMixin 识别分端指令；
 * 3. 在 ScriptManager.load() 前后通知 CommonReloadCoordinator（弥补 KubeJS 6 无插件前后钩子）。
 */
@Mixin(value = ScriptManager.class, remap = false)
public abstract class ScriptManagerMixin {
    @Shadow
    @Final
    public ScriptType scriptType;

    @Inject(method = "loadFromDirectory", at = @At("HEAD"))
    private void commonjs$loadBeforeNativeScripts(CallbackInfo ci) {
        CommonScriptLoader.loadCommonPack((ScriptManager) (Object) this, false);
    }

    @Inject(method = "loadFromDirectory", at = @At("TAIL"))
    private void commonjs$loadAfterNativeScripts(CallbackInfo ci) {
        CommonScriptLoader.loadCommonPack((ScriptManager) (Object) this, true);
    }

    @Inject(method = "loadFile", at = @At("HEAD"))
    private void commonjs$pushSideBeforeLoadFile(ScriptPack pack, ScriptFileInfo info, ScriptSource source, CallbackInfo ci) {
        ScriptHeaderParser.pushLoadingSide(this.scriptType);
    }

    @Inject(method = "loadFile", at = @At("RETURN"))
    private void commonjs$popSideAfterLoadFile(ScriptPack pack, ScriptFileInfo info, ScriptSource source, CallbackInfo ci) {
        ScriptHeaderParser.popLoadingSide();
    }

    @Inject(method = "load", at = @At("HEAD"))
    private void commonjs$beforeScriptsLoaded(CallbackInfo ci) {
        CommonReloadCoordinator.onBeforeScriptsLoaded((ScriptManager) (Object) this);
    }

    @Inject(method = "load", at = @At("TAIL"))
    private void commonjs$afterScriptsLoaded(CallbackInfo ci) {
        CommonReloadCoordinator.onAfterScriptsLoaded((ScriptManager) (Object) this);
    }
}
