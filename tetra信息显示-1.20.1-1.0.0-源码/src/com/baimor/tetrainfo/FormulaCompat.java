package com.baimor.tetrainfo;

import java.lang.reflect.Method;

// 可选的 free_tetra 兼容：只有同时安装原模组时才通过反射读取扩展数据，单独安装本模组时不依赖它。
final class FormulaCompat {
    private FormulaCompat() {}

    private static final Method IS_MERGED_SCHEMATIC_PATH;
    private static final Method EXACT_INTEGRITY_OVERRIDE;
    private static final Method GET_EFFECTS;
    private static final Method EFFECTS_GET;
    private static final Method EFFECT_STAT_LABEL_KEY;
    private static final Method EFFECT_DISPLAY_NAME;

    static {
        Method merged = null;
        Method integrity = null;
        Method getEffects = null;
        Method effectsGet = null;
        Method statLabel = null;
        Method displayName = null;
        try {
            Class<?> extensionManager = Class.forName("com.freetetra.extend.ExtensionManager");
            merged = extensionManager.getMethod("isMergedSchematicPath", String.class);
            integrity = extensionManager.getMethod("exactIntegrityOverride", String.class, int.class);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> api = Class.forName("com.freetetra.api.FreeTetraAPI");
            getEffects = api.getMethod("effects");
            Class<?> registryClass = Class.forName("com.freetetra.api.EffectRegistry");
            effectsGet = registryClass.getMethod("get", String.class);
            Class<?> definitionClass = Class.forName("com.freetetra.api.EffectDefinition");
            statLabel = definitionClass.getMethod("statLabelKey");
            displayName = definitionClass.getMethod("displayName");
        } catch (Throwable ignored) {
        }
        IS_MERGED_SCHEMATIC_PATH = merged;
        EXACT_INTEGRITY_OVERRIDE = integrity;
        GET_EFFECTS = getEffects;
        EFFECTS_GET = effectsGet;
        EFFECT_STAT_LABEL_KEY = statLabel;
        EFFECT_DISPLAY_NAME = displayName;
    }

    static boolean isMergedSchematicPath(String path) {
        if (IS_MERGED_SCHEMATIC_PATH == null) return false;
        try {
            Object result = IS_MERGED_SCHEMATIC_PATH.invoke(null, path);
            return result instanceof Boolean && (Boolean) result;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static Double exactIntegrityOverride(String improvementKey, int level) {
        if (EXACT_INTEGRITY_OVERRIDE == null) return null;
        try {
            Object result = EXACT_INTEGRITY_OVERRIDE.invoke(null, improvementKey, level);
            return result instanceof Number ? ((Number) result).doubleValue() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // 返回 {statLabelKey, displayName}；未安装 free_tetra 或未找到该效果时返回 null。
    static String[] effectInfo(String effectKey) {
        if (GET_EFFECTS == null || EFFECTS_GET == null || EFFECT_STAT_LABEL_KEY == null || EFFECT_DISPLAY_NAME == null) {
            return null;
        }
        try {
            Object registry = GET_EFFECTS.invoke(null);
            if (registry == null) return null;
            Object definition = EFFECTS_GET.invoke(registry, effectKey);
            if (definition == null) return null;
            Object label = EFFECT_STAT_LABEL_KEY.invoke(definition);
            Object name = EFFECT_DISPLAY_NAME.invoke(definition);
            return new String[] {label instanceof String ? (String) label : null,
                    name instanceof String ? (String) name : null};
        } catch (Throwable ignored) {
            return null;
        }
    }
}