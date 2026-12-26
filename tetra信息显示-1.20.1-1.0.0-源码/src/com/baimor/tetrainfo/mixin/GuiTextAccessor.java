package com.baimor.tetrainfo.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import se.mickelus.mutil.gui.GuiText;

@Mixin(GuiText.class)
public interface GuiTextAccessor {
    @Accessor("string")
    String tetraInfo$getRawText();
}
