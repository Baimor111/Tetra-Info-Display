package com.baimor.tetrainfo.mixin;

import com.baimor.tetrainfo.PartFormulaDescriptions;
import com.baimor.tetrainfo.PartFormulaGenerator;
import net.minecraft.locale.Language;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// 拦截语言表查询，在部件/图纸/升级描述原文后追加公式说明。
@Mixin(Language.class)
public abstract class LanguageMixin {
    @Inject(method = "m_6834_", at = @At("HEAD"), cancellable = true)
    private void tetraInfo$appendFormula(String key, CallbackInfoReturnable<String> cir) {
        try {
            String suffix = PartFormulaDescriptions.getSuffix(key);
            if (suffix == null) return;
            String base = ((Language) (Object) this).m_118919_(key, key);
            if (base != null && !key.equals(base)) {
                cir.setReturnValue(base + suffix);
                return;
            }
            String fallbackKey = PartFormulaGenerator.getFallbackTranslationKey(key);
            if (fallbackKey != null) {
                String fallback = ((Language) (Object) this).m_118919_(fallbackKey, fallbackKey);
                if (fallback != null && !fallbackKey.equals(fallback)) {
                    cir.setReturnValue(fallback + suffix);
                    return;
                }
            }
            String body = suffix.startsWith("\n") ? suffix.substring(1) : suffix;
            if (!body.isEmpty()) {
                cir.setReturnValue(body);
            }
        } catch (Throwable ignored) {
        }
    }
}