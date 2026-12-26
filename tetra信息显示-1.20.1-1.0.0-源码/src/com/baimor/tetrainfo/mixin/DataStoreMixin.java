package com.baimor.tetrainfo.mixin;

import com.baimor.tetrainfo.PartFormulaGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 在 Tetra 模块数据加载末尾保存快照，供部件描述公式自动生成使用。
@Mixin(value = se.mickelus.mutil.data.DataStore.class, remap = false)
public class DataStoreMixin {
    @Inject(method = "processData()V", at = @At("TAIL"), remap = false)
    private void tetraInfo$captureData(CallbackInfo ci) {
        try {
            PartFormulaGenerator.onDataStoreProcessed(this);
        } catch (Throwable ignored) {
        }
    }
}