package com.baimor.tetrainfo;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

// 经典工作台描述区域高度固定，按字体换行高度截断可见文本，完整内容交给悬浮提示展示。
public final class DescriptionLayout {
    private DescriptionLayout() {}

    private static final String ELLIPSIS = "§8…";

    public static String fit(Font font, String text, int width, int maxHeight) {
        if (font == null || text == null || text.isEmpty()) return text;
        if (measureHeight(font, text, width) <= maxHeight) return text;
        int end = text.length();
        while (end > 0) {
            String prefix = trimIncompleteFormat(text.substring(0, end));
            String candidate = prefix + ELLIPSIS;
            if (measureHeight(font, candidate, width) <= maxHeight) return candidate;
            end--;
        }
        return "";
    }

    public static List<Component> toLines(String text) {
        List<Component> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        String[] parts = text.split("\n", -1);
        for (String part : parts) lines.add(Component.m_237113_(part));
        return lines;
    }

    private static int measureHeight(Font font, String text, int width) {
        try {
            return font.m_92920_(text, width * 2) / 2;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String trimIncompleteFormat(String text) {
        String result = text;
        while (result.endsWith("§")) {
            result = result.substring(0, result.length() - 1);
        }
        while (result.endsWith(" ")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}