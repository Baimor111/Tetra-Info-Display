package com.baimor.tetrainfo;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import se.mickelus.tetra.effect.ItemEffect;
import se.mickelus.tetra.effect.ReachingEffect;
import se.mickelus.tetra.module.data.MaterialData;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Tetra 材料信息提示。 */
public class MaterialTooltipHandler {

    @SubscribeEvent
    public void onTooltip(ItemTooltipEvent event) {
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        if (player == null || stack == null || stack.m_41619_()) return;
        List<Component> tip = event.getToolTip();

        // 与原 free_tetra 同时加载时由 free_tetra 负责材料提示，避免重复追加
        if (net.minecraftforge.fml.ModList.get().isLoaded("free_tetra")) return;

        // Tetra 材料：按住 Shift 显示原版材料核心数值、附加效果与特性
        appendTetraMaterialTooltip(stack, tip);
    }

    private static Object cachedMaterialMap;
    private static Map<Item, List<MaterialData>> materialByItem = new IdentityHashMap<>();

    // 材料数据被原地修改或覆盖后清理按物品建立的索引，保证提示立即反映新属性。
    public static synchronized void invalidateMaterialCache() {
        cachedMaterialMap = null;
        materialByItem = new IdentityHashMap<>();
    }

    private static void appendTetraMaterialTooltip(ItemStack stack, List<Component> tip) {
        try {
            List<MaterialData> matches = tetraMaterialsFor(stack);
            if (matches == null || matches.isEmpty()) return;

            boolean shift = false;
            try {
                shift = net.minecraft.client.gui.screens.Screen.m_96638_();
            } catch (Throwable ignored) {
            }
            boolean hasSoulMaterial = false;
            for (MaterialData md : matches) {
                if (isSoulMaterial(md)) {
                    hasSoulMaterial = true;
                    break;
                }
            }
            // 灵魂类材料直接显示用途，不要求按住 Shift，也不显示常规数值。
            if (!shift && !hasSoulMaterial) {
                tip.add(Component.m_237113_("§7[Shift] 查看 Tetra 材料属性"));
                return;
            }

            // 同一物品可能对应多个材料定义（如宝石与镶嵌绿宝石、木板具体种类与橡木标签），按类型逐个完整显示
            List<MaterialData> ordered = new ArrayList<>();
            for (MaterialData md : matches) if (md != null) ordered.add(md);
            ordered.sort((a, b) -> {
                int c = Boolean.compare(a.hidden, b.hidden);
                if (c != 0) return c;
                boolean at = a.material == null || a.material.isTagged();
                boolean bt = b.material == null || b.material.isTagged();
                c = Boolean.compare(at, bt);
                if (c != 0) return c;
                return String.valueOf(a.category).compareTo(String.valueOf(b.category));
            });

            String stackName = stack.m_41786_().getString();
            boolean first = true;
            for (MaterialData md : ordered) {
                if (!first) tip.add(Component.m_237113_(""));
                first = false;

                String name = materialName(md, stackName);
                String category = categoryLabel(md.category);
                String header = "§6§l【Tetra 材料】§r §f" + name;
                if (!category.isEmpty()) header += " §8[§e" + category + "§8]";
                tip.add(Component.m_237113_(header));

                if (isSoulMaterial(md)) {
                    String purpose = soulPurpose(md);
                    if (purpose.isEmpty()) purpose = "暂无用途说明";
                    tip.add(Component.m_237113_("§b用途：§f" + purpose));
                    continue;
                }

                double primaryVal = md.primary == null ? 0.0 : md.primary;
                double secondaryVal = md.secondary == null ? 0.0 : md.secondary;
                double tertiaryVal = md.tertiary == null ? 0.0 : md.tertiary;
                tip.add(Component.m_237113_("§7硬度 §f" + num(primaryVal)
                        + "  §7密度 §f" + num(secondaryVal)
                        + "  §7柔韧度 §f" + num(tertiaryVal)));
                tip.add(Component.m_237113_("§7耐久 §f" + num(md.durability)
                        + "  §7完整度 §f+" + num(md.integrityGain) + " §7/ §f-" + num(md.integrityCost)
                        + "  §7魔法容量 §f" + md.magicCapacity));
                tip.add(Component.m_237113_("§7工具等级 §f" + md.toolLevel
                        + "  §7采掘效率 §f" + num(md.toolEfficiency)));

                if (md.effects != null && md.effects.levelMap != null && !md.effects.levelMap.isEmpty()) {
                    List<Map.Entry<ItemEffect, Integer>> entries = new ArrayList<>(md.effects.getLevelMap().entrySet());
                    entries.sort((a, b) -> String.valueOf(a.getKey() == null ? "" : a.getKey().getKey())
                            .compareTo(String.valueOf(b.getKey() == null ? "" : b.getKey().getKey())));
                    tip.add(Component.m_237113_("§d附加效果："));
                    for (Map.Entry<ItemEffect, Integer> e : entries) {
                        if (e.getKey() == null || e.getValue() == null) continue;
                        Float eff = null;
                        try {
                            if (md.effects.efficiencyMap != null && md.effects.efficiencyMap.containsKey(e.getKey())) {
                                eff = md.effects.efficiencyMap.get(e.getKey());
                            }
                        } catch (Throwable ignored) {
                        }
                        String ekey = "";
                        try {
                            ekey = e.getKey().getKey();
                        } catch (Throwable ignored) {
                        }
                        if (ekey == null) ekey = "";
                        String detail = formatEffect(e.getKey(), e.getValue().floatValue(), eff);
                        String ename = tr("tetra.stats." + ekey, ekey);
                        if (isNegativeEffect(ekey)) {
                            tip.add(Component.m_237113_(" §c- §c" + stripColors(ename) + "§c：§c" + stripColors(detail)));
                        } else {
                            tip.add(Component.m_237113_(" §d- §f" + ename + "§7：§f" + detail));
                        }
                    }
                }

                if (md.features != null) {
                    Set<String> features = new LinkedHashSet<>();
                    for (String f : md.features) if (f != null && !f.isEmpty()) features.add(f);
                    if (!features.isEmpty()) {
                        tip.add(Component.m_237113_("§b材料特性："));
                        for (String f : features) {
                            String fname = tr("tetra.material.feature." + f, f);
                            String desc = tr("tetra.material.feature." + f + ".tooltip", "");
                            if (desc.isEmpty()) desc = tr("tetra.material.feature." + f + ".tooltip_extended", "");
                            boolean negative = isNegativeFeature(f);
                            String line = negative ? " §c- §c" + stripColors(fname) : " §b- §f" + fname;
                            if (!desc.isEmpty()) {
                                line += negative ? "§c：" + stripColors(desc) : " §7：§f" + desc;
                            }
                            tip.add(Component.m_237113_(line));
                        }
                    }
                }

                if (md.improvements != null && !md.improvements.isEmpty()) {
                    List<Map.Entry<String, Integer>> imps = new ArrayList<>(md.improvements.entrySet());
                    imps.sort((a, b) -> String.valueOf(a.getKey()).compareTo(String.valueOf(b.getKey())));
                    tip.add(Component.m_237113_("§a材料改进："));
                    for (Map.Entry<String, Integer> im : imps) {
                        String key = im.getKey();
                        if (key == null || key.isEmpty() || im.getValue() == null) continue;
                        int lv = im.getValue();
                        String iname = tr("tetra.improvement." + key + ".name", key);
                        String desc = tr("tetra.improvement." + key + ".description", "");
                        boolean negative = isNegativeImprovement(key);
                        String levelText = lv == 0 ? "" : (negative ? " §cLv." + lv : " §7Lv." + lv);
                        String line = negative
                                ? " §c- §c" + stripColors(iname) + levelText
                                : " §a- §f" + iname + levelText;
                        if ("workable".equals(key)) {
                            int pct = 15 + Math.max(0, lv - 1) * 10;
                            line += negative
                                    ? "§c：赋予模块 可操作 +" + pct + "%（打磨耗时 -" + pct + "%）"
                                    : " §7：赋予模块 §e可操作 +" + pct + "%§7（打磨耗时 -" + pct + "%）";
                            tip.add(Component.m_237113_(line));
                        } else {
                            addImprovementDescriptionLines(tip, line, desc, negative);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isSoulMaterial(MaterialData md) {
        if (md == null || md.category == null) return false;
        String category = md.category.trim();
        int idx = category.indexOf(':');
        if (idx >= 0) category = category.substring(idx + 1);
        return "soul".equalsIgnoreCase(category);
    }

    private static String soulPurpose(MaterialData md) {
        if (md == null || md.key == null || md.key.isEmpty()) return "";
        String purpose = tr("tetra.material." + md.key + ".purpose", "");
        if (purpose.isEmpty() && md.key.indexOf('/') >= 0) {
            purpose = tr("tetra.material." + md.key.replace('/', '_') + ".purpose", "");
        }
        return purpose;
    }

    private static String materialName(MaterialData md, String fallback) {
        if (md == null || md.key == null || md.key.isEmpty()) return fallback;
        String name = tr("tetra.material." + md.key, "");
        if (!name.isEmpty()) return name;
        if (md.key.indexOf('/') >= 0) {
            name = tr("tetra.material." + md.key.replace('/', '_'), "");
            if (!name.isEmpty()) return name;
        }
        return fallback;
    }

    private static String categoryLabel(String category) {
        if (category == null || category.isEmpty()) return "";
        return tr("tetra.variant_category." + category + ".label", category);
    }

    private static void addImprovementDescriptionLines(List<Component> tip, String baseLine, String desc, boolean negative) {
        String safe = desc == null ? "" : desc.replace("\r", "");
        String[] parts = safe.split("\n", -1);
        StringBuilder first = new StringBuilder(baseLine);
        String head = parts.length > 0 ? parts[0] : "";
        if (!head.isEmpty()) {
            first.append(negative ? "§c：" + stripColors(head) : " §7：" + head);
        }
        tip.add(Component.m_237113_(first.toString()));
        for (int i = 1; i < parts.length; i++) {
            String extra = parts[i];
            if (extra == null || extra.trim().isEmpty()) continue;
            tip.add(Component.m_237113_(negative ? " §c" + stripColors(extra) : " " + extra));
        }
    }

    private static boolean isNegativeEffect(String key) {
        return "unstable".equals(key) || "fierySelf".equals(key) || "enderReverb".equals(key);
    }

    private static boolean isNegativeImprovement(String key) {
        if (key == null) return false;
        return "arrested".equals(key) || "crying".equals(key) || key.startsWith("destabilized/");
    }

    private static boolean isNegativeFeature(String feature) {
        return false;
    }

    private static String stripColors(String text) {
        return text == null ? "" : text.replaceAll("§[0-9a-fk-orA-FK-OR]", "");
    }

    private static String formatEffect(ItemEffect effect, float level, Float eff) {
        String key = "";
        try {
            key = effect.getKey();
        } catch (Throwable ignored) {
        }
        if (key == null) key = "";
        String ename = tr("tetra.stats." + key, key);
        float e = eff == null ? Float.NaN : eff;
        String detail;
        if ("criticalStrike".equals(key)) {
            detail = "暴击率 " + num(level) + "%";
            if (!Float.isNaN(e)) detail += "，暴击伤害 " + num(e * 100.0) + "%";
        } else if ("reaching".equals(key)) {
            double bonus = 0.0;
            boolean ok = false;
            try {
                bonus = ReachingEffect.getOffset((int) level, 9.0) * 100.0;
                ok = true;
            } catch (Throwable ignored) {
            }
            if (ok) {
                detail = "目标距离 3 格时 +" + Math.round(bonus) + "% 采集与攻击加成";
                if (!Float.isNaN(e)) detail += "，远程伤害系数 " + num(e) + "×";
            } else {
                detail = "等级 " + num(level);
                if (!Float.isNaN(e)) detail += "，远程伤害系数 " + num(e) + "×";
            }
        } else if ("stabilizing".equals(key)) {
            detail = "有效魔力容量 +" + num(level) + "%";
        } else if ("unstable".equals(key)) {
            detail = "有效魔力容量 -" + num(level) + "%";
        } else if ("fierySelf".equals(key)) {
            detail = (!Float.isNaN(e) ? num(e * 100.0) + "% 几率点燃自身" : "有几率点燃自身")
                    + "，持续 " + num(level) + " 秒";
        } else if ("enderReverb".equals(key)) {
            detail = "基础触发概率 " + (!Float.isNaN(e) ? num(e * 100.0) + "%" : "—");
        } else if ("janking".equals(key)) {
            detail = "吸取半径 " + num(level) + " 格";
            if (!Float.isNaN(e)) detail += "，" + num(e * 100.0) + "% 几率生成末影螨";
        } else if ("intuit".equals(key)) {
            detail = "经验转化打磨进度的 " + num(level) + " 倍";
        } else {
            detail = "等级 " + num(level);
            if (!Float.isNaN(e) && Math.abs(e - level) > 1e-4) detail += "，效果强度 " + num(e);
        }
        return detail;
    }

    private static List<MaterialData> tetraMaterialsFor(ItemStack stack) {
        if (stack == null || stack.m_41619_()) return null;
        Item item = stack.m_41720_();
        if (item == null) return null;
        try {
            se.mickelus.tetra.data.DataManager inst = se.mickelus.tetra.data.DataManager.instance;
            if (inst == null || inst.materialData == null) return null;
            Map<net.minecraft.resources.ResourceLocation, MaterialData> data = inst.materialData.getData();
            if (data == null) return null;
            if (data != cachedMaterialMap) {
                cachedMaterialMap = data;
                Map<Item, List<MaterialData>> idx = new IdentityHashMap<>();
                for (MaterialData md : data.values()) {
                    if (md == null || md.material == null || !md.material.isValid()) continue;
                    try {
                        ItemStack[] arr = md.material.getApplicableItemStacks();
                        if (arr == null) continue;
                        for (ItemStack st : arr) {
                            if (st == null || st.m_41619_()) continue;
                            Item it = st.m_41720_();
                            if (it == null) continue;
                            List<MaterialData> list = idx.computeIfAbsent(it, k -> new ArrayList<>());
                            if (!list.contains(md)) list.add(md);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                materialByItem = idx;
            }
            return materialByItem.get(item);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String tr(String key, String fallback) {
        try {
            String s = Component.m_237115_(key).getString();
            if (s != null && !s.isEmpty() && !s.equals(key)) return s;
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static String num(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.005) return String.valueOf((long) Math.rint(v));
        String s = String.format("%.2f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String roman(int lvl) {
        switch (lvl) {
            case 1: return "I";
            case 2: return "II";
            case 3: return "III";
            case 4: return "IV";
            case 5: return "V";
            case 6: return "VI";
            case 7: return "VII";
            case 8: return "VIII";
            case 9: return "IX";
            case 10: return "X";
            default: return String.valueOf(lvl);
        }
    }

    private static String fmt(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.05) return String.valueOf((long) Math.rint(v));
        return String.format("%.1f", v);
    }
}