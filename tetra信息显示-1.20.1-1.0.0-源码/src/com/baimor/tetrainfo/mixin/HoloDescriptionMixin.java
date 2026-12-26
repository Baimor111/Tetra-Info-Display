package com.baimor.tetrainfo.mixin;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import se.mickelus.tetra.items.modular.impl.holo.gui.craft.schematic.HoloDescription;

import java.util.ArrayList;
import java.util.List;

// 全息工作台的描述来自单个翻译组件，原版悬浮提示不会把其中的换行拆成多行，这里改为逐行组件。
@Mixin(HoloDescription.class)
public abstract class HoloDescriptionMixin {
    @Shadow
    private List<Component> tooltip;

    @Inject(method = "update([Lse/mickelus/tetra/module/schematic/OutcomePreview;)V", at = @At("RETURN"))
    private void tetraInfo$splitPreviewDescription(CallbackInfo ci) {
        tetraInfo$splitTooltipLines();
    }

    @Inject(method = "update(Lse/mickelus/tetra/module/schematic/UpgradeSchematic;Lnet/minecraft/world/item/ItemStack;)V", at = @At("RETURN"))
    private void tetraInfo$splitSchematicDescription(CallbackInfo ci) {
        tetraInfo$splitTooltipLines();
    }

    private void tetraInfo$splitTooltipLines() {
        try {
            if (this.tooltip == null || this.tooltip.size() != 1) return;
            String text = this.tooltip.get(0).getString();
            if (text == null || text.indexOf('\n') < 0) return;
            String[] parts = text.split("\n", -1);
            List<Component> lines = new ArrayList<>(parts.length);
            for (String part : parts) lines.add(Component.m_237113_(part));
            this.tooltip = lines;
        } catch (Throwable ignored) {
        }
    }
}