package com.baimor.tetrainfo.mixin;

import com.baimor.tetrainfo.PartFormulaGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// ImprovementStore 会覆盖 processData 并展开材料升级，在展开前抓取原始升级模板数据。
@Mixin(value = se.mickelus.tetra.data.ImprovementStore.class, remap = false)
public class ImprovementStoreMixin {
    @Inject(method = "processData()V", at = @At("HEAD"), remap = false)
    private void tetraInfo$captureImprovements(CallbackInfo ci) {
        try {
            PartFormulaGenerator.onImprovementStoreProcessData(this);
        } catch (Throwable ignored) {
        }
    }
}