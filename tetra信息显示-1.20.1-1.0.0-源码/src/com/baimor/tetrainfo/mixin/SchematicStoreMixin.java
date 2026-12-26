package com.baimor.tetrainfo.mixin;

import com.baimor.tetrainfo.PartFormulaGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 在 SchematicStore 按材料展开 outcomes 后仍需原始图纸快照，用于图纸描述公式。
@Mixin(value = se.mickelus.tetra.data.SchematicStore.class, remap = false)
public class SchematicStoreMixin {
    @Inject(method = "processData()V", at = @At("TAIL"), remap = false)
    private void tetraInfo$captureSchematics(CallbackInfo ci) {
        try {
            PartFormulaGenerator.onSchematicStoreProcessData(this);
        } catch (Throwable ignored) {
        }
    }
}