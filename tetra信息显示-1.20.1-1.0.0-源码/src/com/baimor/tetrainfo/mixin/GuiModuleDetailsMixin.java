package com.baimor.tetrainfo.mixin;

import com.baimor.tetrainfo.DescriptionLayout;
import com.baimor.tetrainfo.DescriptionTooltipElement;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import se.mickelus.mutil.gui.GuiElement;
import se.mickelus.mutil.gui.GuiTextSmall;
import se.mickelus.tetra.blocks.workbench.gui.GuiModuleDetails;

// 部件详情面板描述超出固定高度时截断显示，悬浮在描述区域可查看完整内容。
@Mixin(GuiModuleDetails.class)
public abstract class GuiModuleDetailsMixin {
    @Shadow
    private GuiTextSmall description;

    @Unique
    private DescriptionTooltipElement tetraInfo$tooltipArea;

    @Inject(method = "update(Lse/mickelus/tetra/module/ItemModule;Lnet/minecraft/world/item/ItemStack;)V", at = @At("RETURN"))
    private void tetraInfo$fitDescription(CallbackInfo ci) {
        try {
            if (this.description == null || !this.description.isVisible()) {
                if (this.tetraInfo$tooltipArea != null) this.tetraInfo$tooltipArea.setVisible(false);
                return;
            }
            String fullText = ((GuiTextAccessor) (Object) this.description).tetraInfo$getRawText();
            if (fullText == null) return;
            int panelHeight = ((GuiElement) (Object) this).getHeight();
            int maxHeight = Math.max(4, panelHeight - this.description.getY() - 8);
            String fitted = DescriptionLayout.fit(Minecraft.m_91087_().f_91062_, fullText, this.description.getWidth(), maxHeight);
            if (!fitted.equals(fullText)) {
                this.description.setString(fitted);
                if (this.tetraInfo$tooltipArea == null) {
                    this.tetraInfo$tooltipArea = new DescriptionTooltipElement(
                            this.description.getX(), this.description.getY(), this.description.getWidth(), maxHeight);
                    ((GuiElement) (Object) this).addChild(this.tetraInfo$tooltipArea);
                }
                this.tetraInfo$tooltipArea.setTooltipLines(DescriptionLayout.toLines(fullText));
                this.tetraInfo$tooltipArea.setVisible(true);
            } else if (this.tetraInfo$tooltipArea != null) {
                this.tetraInfo$tooltipArea.setVisible(false);
            }
        } catch (Throwable ignored) {
        }
    }
}