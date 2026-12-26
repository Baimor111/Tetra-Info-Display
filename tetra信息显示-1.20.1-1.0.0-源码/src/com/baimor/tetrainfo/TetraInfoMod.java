package com.baimor.tetrainfo;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(TetraInfoMod.MODID)
public class TetraInfoMod {
    public static final String MODID = "tetra_info_display";
    public static final String DISPLAY_NAME = "tetra信息显示";
    private static final Logger LOGGER = LogManager.getLogger(MODID);

    public TetraInfoMod() {
        PartFormulaDescriptions.init();
        MinecraftForge.EVENT_BUS.register(new MaterialTooltipHandler());
        LOGGER.info("{} 已加载", DISPLAY_NAME);
    }
}
