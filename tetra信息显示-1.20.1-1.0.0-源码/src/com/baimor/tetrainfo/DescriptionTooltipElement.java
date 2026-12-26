package com.baimor.tetrainfo;

import net.minecraft.network.chat.Component;
import se.mickelus.mutil.gui.GuiElement;

import java.util.List;

// 覆盖描述区域的透明交互层，只负责在悬浮时返回完整描述。
public class DescriptionTooltipElement extends GuiElement {
    private List<Component> tooltip;

    public DescriptionTooltipElement(int x, int y, int width, int height) {
        super(x, y, width, height);
    }

    public void setTooltipLines(List<Component> tooltip) {
        this.tooltip = tooltip;
    }

    @Override
    public List<Component> getTooltipLines() {
        if (this.hasFocus() && this.tooltip != null && !this.tooltip.isEmpty()) return this.tooltip;
        return null;
    }
}