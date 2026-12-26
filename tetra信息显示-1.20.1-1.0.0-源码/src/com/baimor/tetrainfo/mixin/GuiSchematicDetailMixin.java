package com.baimor.tetrainfo.mixin;

import com.baimor.tetrainfo.DescriptionLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import se.mickelus.mutil.gui.GuiElement;
import se.mickelus.mutil.gui.GuiTextSmall;
import se.mickelus.tetra.blocks.workbench.gui.GuiSchematicDetail;

import java.util.List;

// 图纸详情面板：描述过长时截断可见文本，悬浮提示保留完整多行内容。
@Mixin(GuiSchematicDetail.class)
public abstract class GuiSchematicDetailMixin {
    @Shadow
    private GuiTextSmall description;

    @Shadow
    private List<Component> descriptionTooltip;

    @Inject(method = "update(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lse/mickelus/tetra/blocks/workbench/WorkbenchTile;Lse/mickelus/tetra/module/schematic/UpgradeSchematic;Lnet/minecraft/world/item/ItemStack;Ljava/lang/String;[Lnet/minecraft/world/item/ItemStack;Ljava/util/Map;Lnet/minecraft/world/entity/player/Player;)V", at = @At("RETURN"))
    private void tetraInfo$fitDescription(CallbackInfo ci) {
        try {
            if (this.description == null) return;
            String fullText = ((GuiTextAccessor) (Object) this.description).tetraInfo$getRawText();
            if (fullText == null) return;
            int panelHeight = ((GuiElement) (Object) this).getHeight();
            int maxHeight = Math.max(4, panelHeight - this.description.getY() - 8);
            String fitted = DescriptionLayout.fit(Minecraft.m_91087_().f_91062_, fullText, this.description.getWidth(), maxHeight);
            if (!fitted.equals(fullText)) this.description.setString(fitted);
            this.description.setHeight(maxHeight);
            this.descriptionTooltip = DescriptionLayout.toLines(fullText);
        } catch (Throwable ignored) {
        }
    }
}