package com.baimor.tetrainfo;

import com.google.common.collect.Multimap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraftforge.common.ToolAction;
import se.mickelus.mutil.data.DataStore;
import se.mickelus.tetra.effect.ItemEffect;
import se.mickelus.tetra.module.data.EffectData;
import se.mickelus.tetra.module.data.ImprovementData;
import se.mickelus.tetra.module.data.MaterialData;
import se.mickelus.tetra.module.data.MaterialImprovementData;
import se.mickelus.tetra.module.data.MaterialMultiplier;
import se.mickelus.tetra.module.data.MaterialVariantData;
import se.mickelus.tetra.module.data.ModuleData;
import se.mickelus.tetra.module.data.TierData;
import se.mickelus.tetra.module.data.ToolData;
import se.mickelus.tetra.module.data.VariantData;
import se.mickelus.tetra.module.schematic.OutcomeDefinition;
import se.mickelus.tetra.module.schematic.SchematicDefinition;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// 运行时按模块数据自动生成部件/图纸描述公式，模块数据会在扩展材料变体前做快照，配置中的手动条目优先。
public final class PartFormulaGenerator {
    private PartFormulaGenerator() {}

    private static final String MODULE_PREFIX = "tetra.module.";
    private static final String SCHEMATIC_PREFIX = "tetra/schematic/";
    private static final String VARIANT_PREFIX = "tetra.variant.";
    private static final String IMPROVEMENT_PREFIX = "tetra.improvement.";
    private static final String DESC_SUFFIX = ".description";
    private static final String EMPTY_LINE = "§8本部件无直接数值影响";
    private static final String EMPTY_IMPROVEMENT_LINE = "§8本升级无直接数值影响";
    private static final String MATERIAL_EXTRA_LINE = "§8另加材料自带属性与效果";
    private static final Map<String, Integer> ARMOR_BODY_DURABILITY_FLOOR = createArmorBodyDurabilityFloor();
    private static final Map<String, String> ARMOR_BODY_ARMOR_FORMULA = createArmorBodyArmorFormula();

    private static final Map<String, String> EFFECT_NAMES = createEffectNames();
    private static final Map<String, String> ATTRIBUTE_NAMES = createAttributeNames();
    private static final Map<String, String> TOOL_NAMES = createToolNames();

    private static volatile Map<String, ModuleSnapshot> rawModules = Collections.emptyMap();
    private static volatile Map<String, String> variantToModule = Collections.emptyMap();
    private static volatile Map<String, List<ImprovementSnapshot>> rawImprovements = Collections.emptyMap();
    private static volatile List<SchematicSnapshot> rawSchematics = Collections.emptyList();
    private static volatile boolean schematicSnapshotReady = false;
    private static volatile Map<String, List<String>> schematicModules = null;
    private static volatile Map<String, List<SchematicImprovement>> schematicImprovements = null;
    private static final Map<String, List<String>> cache = new ConcurrentHashMap<>();

    // 在 DataStore.processData 末尾抓取尚未展开材料变体的模块快照，并清理相关缓存。
    public static void onDataStoreProcessed(Object storeObject) {
        try {
            if (!(storeObject instanceof DataStore)) return;
            DataStore<?> store = (DataStore<?>) storeObject;
            String directory = store.getDirectory();
            if ("modules".equals(directory)) {
                Map<String, ModuleSnapshot> snapshots = new HashMap<>();
                Map<String, String> variantMap = new HashMap<>();
                Map<?, ?> data = store.getData();
                if (data != null) {
                    for (Map.Entry<?, ?> entry : data.entrySet()) {
                        if (!(entry.getKey() instanceof ResourceLocation) || !(entry.getValue() instanceof ModuleData)) continue;
                        ResourceLocation location = (ResourceLocation) entry.getKey();
                        ModuleData moduleData = (ModuleData) entry.getValue();
                        String key = stripNamespace(location.m_135815_());
                        VariantData[] variants = moduleData.variants == null ? new VariantData[0] : moduleData.variants.clone();
                        ModuleSnapshot snapshot = new ModuleSnapshot(key, variants);
                        snapshots.put(key, snapshot);
                        if (moduleData.slotSuffixes != null) {
                            for (String suffix : moduleData.slotSuffixes) {
                                if (suffix != null && !suffix.isEmpty()) snapshots.put(key + suffix, snapshot);
                            }
                        }
                        for (VariantData variant : variants) {
                            if (variant != null && variant.key != null && !variant.key.isEmpty()) {
                                variantMap.putIfAbsent(variant.key, key);
                            }
                        }
                    }
                }
                rawModules = Collections.unmodifiableMap(snapshots);
                variantToModule = Collections.unmodifiableMap(variantMap);
                schematicSnapshotReady = false;
                schematicModules = null;
                schematicImprovements = null;
                cache.clear();
            } else if ("schematics".equals(directory) || "materials".equals(directory)) {
                if ("schematics".equals(directory)) {
                    schematicModules = null;
                    schematicImprovements = null;
                }
                cache.clear();
            }
        } catch (Throwable ignored) {
        }
    }

    // ImprovementStore 会覆盖 DataStore.processData 并展开材料升级，在展开前抓取原始升级模板数据。
    public static void onImprovementStoreProcessData(Object storeObject) {
        try {
            if (!(storeObject instanceof DataStore)) return;
            DataStore<?> store = (DataStore<?>) storeObject;
            Map<String, List<ImprovementSnapshot>> snapshots = new LinkedHashMap<>();
            Map<?, ?> data = store.getData();
            if (data != null) {
                for (Map.Entry<?, ?> entry : data.entrySet()) {
                    Object value = entry.getValue();
                    if (!(value instanceof ImprovementData[])) continue;
                    for (ImprovementData improvement : (ImprovementData[]) value) {
                        if (improvement == null) continue;
                        String key = normalizeImprovementKey(improvement.key);
                        if (key == null || key.isEmpty()) continue;
                        MaterialMultiplier extract = null;
                        ResourceLocation[] materialPrefixes = null;
                        if (improvement instanceof MaterialImprovementData) {
                            MaterialImprovementData materialImprovement = (MaterialImprovementData) improvement;
                            extract = materialImprovement.extract;
                            materialPrefixes = materialImprovement.materials;
                        }
                        ImprovementSnapshot snapshot = new ImprovementSnapshot(key, improvement, extract, materialPrefixes);
                        snapshots.computeIfAbsent(key, k -> new ArrayList<>()).add(snapshot);
                    }
                }
            }
            LinkedHashMap<String, List<ImprovementSnapshot>> frozen = new LinkedHashMap<>();
            for (Map.Entry<String, List<ImprovementSnapshot>> entry : snapshots.entrySet()) {
                frozen.put(entry.getKey(), Collections.unmodifiableList(new ArrayList<>(entry.getValue())));
            }
            rawImprovements = Collections.unmodifiableMap(frozen);
            schematicImprovements = null;
            cache.clear();
        } catch (Throwable ignored) {
        }
    }

    // SchematicStore 会覆盖 DataStore.processData 并写入图纸路径，随后 Tetra 监听器才按全部材料展开 outcomes。
    public static void onSchematicStoreProcessData(Object storeObject) {
        try {
            if (!(storeObject instanceof DataStore)) return;
            DataStore<?> store = (DataStore<?>) storeObject;
            List<SchematicSnapshot> snapshots = new ArrayList<>();
            Map<?, ?> data = store.getData();
            if (data != null) {
                for (Map.Entry<?, ?> entry : data.entrySet()) {
                    if (!(entry.getKey() instanceof ResourceLocation) || !(entry.getValue() instanceof SchematicDefinition)) continue;
                    ResourceLocation location = (ResourceLocation) entry.getKey();
                    SchematicDefinition definition = (SchematicDefinition) entry.getValue();
                    if (definition == null) continue;
                    // 合并的多级直接升级图纸包含多个等级的 outcome，不参与按等级收集的自动公式行，
                    // 否则同一描述下会把各等级取值合并成“或”列表。
                    if (FormulaCompat.isMergedSchematicPath(location.m_135815_())) continue;
                    OutcomeDefinition[] outcomes = definition.outcomes == null
                            ? new OutcomeDefinition[0]
                            : definition.outcomes.clone();
                    snapshots.add(new SchematicSnapshot(location.m_135815_(), definition.key, definition.localizationKey, outcomes));
                }
            }
            rawSchematics = Collections.unmodifiableList(snapshots);
            schematicSnapshotReady = true;
            schematicModules = null;
            schematicImprovements = null;
            cache.clear();
        } catch (Throwable ignored) {
        }
    }

    // 获取某语言键自动生成的公式行，无对应部件或生成失败时返回 null。
    public static List<String> getGeneratedLines(String translationKey) {
        if (translationKey == null || !isFormulaCandidate(translationKey)) return null;
        List<String> existing = cache.get(translationKey);
        if (existing != null) return existing.isEmpty() ? null : existing;
        List<String> generated = computeLines(translationKey);
        if (generated == null && translationKey.startsWith(SCHEMATIC_PREFIX)
                && (schematicModules == null || schematicImprovements == null)) {
            return null;
        }
        List<String> safe = generated == null || generated.isEmpty()
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(generated));
        cache.put(translationKey, safe);
        return safe.isEmpty() ? null : safe;
    }

    private static boolean isFormulaCandidate(String key) {
        return (key.startsWith(MODULE_PREFIX) || key.startsWith(SCHEMATIC_PREFIX)
                || key.startsWith(VARIANT_PREFIX) || key.startsWith(IMPROVEMENT_PREFIX))
                && key.endsWith(DESC_SUFFIX);
    }

    // 带槽位后缀的模块键可回退到基础模块描述键，例如 double/basic_axe_left -> double/basic_axe。
    public static String getFallbackTranslationKey(String translationKey) {
        try {
            if (translationKey == null || !translationKey.startsWith(MODULE_PREFIX) || !translationKey.endsWith(DESC_SUFFIX)) {
                return null;
            }
            String moduleKey = translationKey.substring(MODULE_PREFIX.length(), translationKey.length() - DESC_SUFFIX.length());
            ModuleSnapshot snapshot = findModule(moduleKey);
            if (snapshot != null && !snapshot.canonicalKey.equals(stripNamespace(moduleKey))) {
                return MODULE_PREFIX + snapshot.canonicalKey + DESC_SUFFIX;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static List<String> computeLines(String translationKey) {
        try {
            if (translationKey.startsWith(MODULE_PREFIX) && translationKey.endsWith(DESC_SUFFIX)) {
                String moduleKey = translationKey.substring(MODULE_PREFIX.length(), translationKey.length() - DESC_SUFFIX.length());
                ModuleSnapshot snapshot = findModule(moduleKey);
                return snapshot == null ? null : generateForModule(snapshot);
            }
            if (translationKey.startsWith(SCHEMATIC_PREFIX) && translationKey.endsWith(DESC_SUFFIX)) {
                String path = translationKey.substring(SCHEMATIC_PREFIX.length(), translationKey.length() - DESC_SUFFIX.length());
                FormulaAccumulator accumulator = new FormulaAccumulator();
                boolean matched = false;
                List<String> moduleKeys = getSchematicModuleMap().get(path);
                if (moduleKeys != null) {
                    for (String moduleKey : moduleKeys) {
                        ModuleSnapshot snapshot = findModule(moduleKey);
                        if (snapshot != null) {
                            collectModuleSnapshot(snapshot, accumulator);
                            matched = true;
                        }
                    }
                }
                List<SchematicImprovement> improvementRefs = getSchematicImprovementMap().get(path);
                if (improvementRefs != null) {
                    for (SchematicImprovement ref : improvementRefs) {
                        if (collectSchematicImprovement(ref, accumulator)) matched = true;
                    }
                }
                if (!matched) return null;
                return finishImprovementAccumulator(accumulator);
            }
            if (translationKey.startsWith(VARIANT_PREFIX) && translationKey.endsWith(DESC_SUFFIX)) {
                String variantKey = translationKey.substring(VARIANT_PREFIX.length(), translationKey.length() - DESC_SUFFIX.length());
                String moduleKey = variantToModule.get(variantKey);
                ModuleSnapshot snapshot = moduleKey == null ? null : findModule(moduleKey);
                return snapshot == null ? null : generateForModule(snapshot);
            }
            if (translationKey.startsWith(IMPROVEMENT_PREFIX) && translationKey.endsWith(DESC_SUFFIX)) {
                String improvementKey = translationKey.substring(IMPROVEMENT_PREFIX.length(), translationKey.length() - DESC_SUFFIX.length());
                return generateForImprovementDescription(improvementKey);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static ModuleSnapshot findModule(String moduleKey) {
        if (moduleKey == null) return null;
        String normalized = stripNamespace(moduleKey);
        ModuleSnapshot snapshot = rawModules.get(normalized);
        if (snapshot != null) return snapshot;
        while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        return rawModules.get(normalized);
    }

    private static Map<String, List<String>> getSchematicModuleMap() {
        Map<String, List<String>> current = schematicModules;
        if (current != null) return current;
        synchronized (PartFormulaGenerator.class) {
            if (schematicModules != null) return schematicModules;
            if (!schematicSnapshotReady) return Collections.emptyMap();
            LinkedHashMap<String, LinkedHashSet<String>> collected = new LinkedHashMap<>();
            for (SchematicSnapshot schematic : rawSchematics) {
                if (schematic == null || schematic.outcomes == null) continue;
                List<String> moduleKeys = new ArrayList<>();
                for (OutcomeDefinition outcome : schematic.outcomes) {
                    if (outcome == null || outcome.moduleKey == null) continue;
                    String moduleKey = outcome.moduleKey.trim();
                    if (!moduleKey.isEmpty() && !moduleKeys.contains(moduleKey)) moduleKeys.add(moduleKey);
                }
                if (moduleKeys.isEmpty()) continue;
                addSchematicKeys(collected, schematic.path, moduleKeys);
                addSchematicKeys(collected, schematic.key, moduleKeys);
                addSchematicKeys(collected, schematic.localizationKey, moduleKeys);
            }
            LinkedHashMap<String, List<String>> result = new LinkedHashMap<>();
            for (Map.Entry<String, LinkedHashSet<String>> entry : collected.entrySet()) {
                result.put(entry.getKey(), Collections.unmodifiableList(new ArrayList<>(entry.getValue())));
            }
            schematicModules = Collections.unmodifiableMap(result);
            return schematicModules;
        }
    }

    private static void addSchematicKeys(Map<String, LinkedHashSet<String>> target, String key, List<String> moduleKeys) {
        if (key == null) return;
        String normalized = key.trim().replace('\\', '/');
        if (normalized.isEmpty()) return;
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        LinkedHashSet<String> set = target.computeIfAbsent(normalized, k -> new LinkedHashSet<>());
        set.addAll(moduleKeys);
    }

    private static Map<String, List<SchematicImprovement>> getSchematicImprovementMap() {
        Map<String, List<SchematicImprovement>> current = schematicImprovements;
        if (current != null) return current;
        synchronized (PartFormulaGenerator.class) {
            if (schematicImprovements != null) return schematicImprovements;
            if (!schematicSnapshotReady) return Collections.emptyMap();
            LinkedHashMap<String, LinkedHashMap<String, SchematicImprovement>> collected = new LinkedHashMap<>();
            for (SchematicSnapshot schematic : rawSchematics) {
                if (schematic == null || schematic.outcomes == null) continue;
                LinkedHashMap<String, SchematicImprovement> refs = new LinkedHashMap<>();
                for (OutcomeDefinition outcome : schematic.outcomes) {
                    if (outcome == null || outcome.improvements == null || outcome.improvements.isEmpty()) continue;
                    for (Map.Entry<String, Integer> improvementEntry : outcome.improvements.entrySet()) {
                        String rawKey = improvementEntry.getKey();
                        if (rawKey == null) continue;
                        String trimmed = rawKey.trim();
                        if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                        String normalizedKey = normalizeImprovementKey(trimmed);
                        if (normalizedKey == null || normalizedKey.isEmpty()) continue;
                        int level = improvementEntry.getValue() == null ? 0 : improvementEntry.getValue();
                        String id = normalizedKey + "|" + level;
                        refs.putIfAbsent(id, new SchematicImprovement(normalizedKey, level));
                    }
                }
                if (refs.isEmpty()) continue;
                List<SchematicImprovement> refList = new ArrayList<>(refs.values());
                addSchematicImprovementKeys(collected, schematic.path, refList);
                addSchematicImprovementKeys(collected, schematic.key, refList);
                addSchematicImprovementKeys(collected, schematic.localizationKey, refList);
            }
            LinkedHashMap<String, List<SchematicImprovement>> result = new LinkedHashMap<>();
            for (Map.Entry<String, LinkedHashMap<String, SchematicImprovement>> entry : collected.entrySet()) {
                result.put(entry.getKey(), Collections.unmodifiableList(new ArrayList<>(entry.getValue().values())));
            }
            schematicImprovements = Collections.unmodifiableMap(result);
            return schematicImprovements;
        }
    }

    private static void addSchematicImprovementKeys(Map<String, LinkedHashMap<String, SchematicImprovement>> target, String key, List<SchematicImprovement> refs) {
        if (key == null) return;
        String normalized = key.trim().replace('\\', '/');
        if (normalized.isEmpty()) return;
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        LinkedHashMap<String, SchematicImprovement> set = target.computeIfAbsent(normalized, k -> new LinkedHashMap<>());
        for (SchematicImprovement ref : refs) {
            set.putIfAbsent(ref.improvementKey + "|" + ref.level, ref);
        }
    }

    private static String normalizeImprovementKey(String key) {
        if (key == null) return null;
        String normalized = stripNamespace(key);
        if (normalized == null) return null;
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        return normalized;
    }

    private static List<ImprovementSnapshot> findImprovementSnapshots(String key) {
        String normalized = normalizeImprovementKey(key);
        if (normalized == null || normalized.isEmpty()) return Collections.emptyList();
        List<ImprovementSnapshot> exact = rawImprovements.get(normalized);
        if (exact != null) return exact;
        if (!normalized.endsWith("/")) {
            List<ImprovementSnapshot> withSlash = rawImprovements.get(normalized + "/");
            if (withSlash != null) return withSlash;
        }
        String bestPrefix = null;
        List<ImprovementSnapshot> best = null;
        for (Map.Entry<String, List<ImprovementSnapshot>> entry : rawImprovements.entrySet()) {
            String rawKey = entry.getKey();
            if (!rawKey.endsWith("/") || !normalized.startsWith(rawKey)) continue;
            if (bestPrefix == null || rawKey.length() > bestPrefix.length()) {
                bestPrefix = rawKey;
                best = entry.getValue();
            }
        }
        return best == null ? Collections.emptyList() : best;
    }

    private static boolean collectSchematicImprovement(SchematicImprovement ref, FormulaAccumulator accumulator) {
        boolean any = false;
        for (ImprovementSnapshot snapshot : findImprovementSnapshots(ref.improvementKey)) {
            if (snapshot.level() != ref.level) continue;
            if (snapshot.extract != null && materialHasInherentExtras(snapshot.materialPrefixes)) accumulator.materialExtras = true;
            Double exactIntegrity = FormulaCompat.exactIntegrityOverride(ref.improvementKey, ref.level);
            collectVariant(snapshot.data, snapshot.extract, accumulator, exactIntegrity);
            any = true;
        }
        return any;
    }

    private static List<String> generateForImprovementDescription(String improvementKey) {
        List<ImprovementSnapshot> snapshots = findImprovementSnapshots(improvementKey);
        if (snapshots.isEmpty()) return null;
        int firstLevel = snapshots.get(0).level();
        boolean multipleLevels = false;
        boolean hasZeroLevel = firstLevel == 0;
        for (int i = 1; i < snapshots.size(); i++) {
            int level = snapshots.get(i).level();
            if (level != firstLevel) multipleLevels = true;
            if (level == 0) hasZeroLevel = true;
        }
        if (multipleLevels && !hasZeroLevel) return null;
        int selectedLevel = multipleLevels ? 0 : firstLevel;
        FormulaAccumulator accumulator = new FormulaAccumulator();
        boolean any = false;
        for (ImprovementSnapshot snapshot : snapshots) {
            if (snapshot.level() != selectedLevel) continue;
            if (snapshot.extract != null && materialHasInherentExtras(snapshot.materialPrefixes)) accumulator.materialExtras = true;
            Double exactIntegrity = FormulaCompat.exactIntegrityOverride(snapshot.key, snapshot.level());
            collectVariant(snapshot.data, snapshot.extract, accumulator, exactIntegrity);
            any = true;
        }
        if (!any) return null;
        return finishImprovementAccumulator(accumulator);
    }

    private static List<String> generateForModule(ModuleSnapshot snapshot) {
        FormulaAccumulator accumulator = new FormulaAccumulator();
        collectModuleSnapshot(snapshot, accumulator);
        return finishAccumulator(accumulator);
    }

    private static void collectModuleSnapshot(ModuleSnapshot snapshot, FormulaAccumulator accumulator) {
        if (snapshot == null || snapshot.variants == null) return;
        Integer armorDurabilityFloor = ARMOR_BODY_DURABILITY_FLOOR.get(snapshot.canonicalKey);
        String armorFormula = ARMOR_BODY_ARMOR_FORMULA.get(snapshot.canonicalKey);
        for (VariantData variant : snapshot.variants) {
            if (variant == null) continue;
            // 可改装护甲基体里同时存在材料变体与用于转换原版锁链甲/海龟壳的固定变体，
            // 公式只应由材料变体给出，否则固定数值会被拼成“或 6 / 或 3 / 或 240”。
            if (armorDurabilityFloor != null && !(variant instanceof MaterialVariantData)) continue;
            MaterialMultiplier extract = null;
            if (variant instanceof MaterialVariantData) {
                MaterialVariantData materialVariant = (MaterialVariantData) variant;
                extract = materialVariant.extract;
                if (materialHasInherentExtras(materialVariant.materials)) accumulator.materialExtras = true;
            }
            collectVariant(variant, extract, accumulator);
        }
        if (armorDurabilityFloor != null) {
            normalizeModularArmorBody(accumulator, armorDurabilityFloor, armorFormula);
        }
    }

    private static void normalizeModularArmorBody(FormulaAccumulator accumulator, int durabilityFloor, String armorFormula) {
        LinkedHashSet<String> armor = accumulator.attributes.get("generic.armor");
        if (armor != null && armorFormula != null) {
            armor.clear();
            armor.add(armorFormula);
        }
        LinkedHashSet<String> toughness = accumulator.attributes.get("generic.armor_toughness");
        if (toughness != null) {
            toughness.clear();
            toughness.add("柔韧度 × 1（宝石：硬度 × 0.5）");
        }
        LinkedHashSet<String> knockback = accumulator.attributes.get("generic.knockback_resistance");
        if (knockback != null) {
            knockback.clear();
            knockback.add("10%");
        }
        SpecialEntry durability = accumulator.specials.get("耐久度");
        if (durability != null && !durability.formulas.isEmpty()) {
            List<String> normalized = new ArrayList<>();
            for (String formula : durability.formulas) {
                normalized.add("max(" + durabilityFloor + ", " + formula + ")");
            }
            durability.formulas.clear();
            durability.formulas.addAll(normalized);
        }
    }

    private static Map<String, Integer> createArmorBodyDurabilityFloor() {
        LinkedHashMap<String, Integer> map = new LinkedHashMap<>();
        map.put("modular_armor/head_body", 165);
        map.put("modular_armor/head_safe", 165);
        map.put("modular_armor/chest_body", 240);
        map.put("modular_armor/chest_guardian", 240);
        map.put("modular_armor/legs_body", 225);
        map.put("modular_armor/legs_agile", 225);
        map.put("modular_armor/feet_body", 195);
        map.put("modular_armor/feet_explorer", 195);
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> createArmorBodyArmorFormula() {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        map.put("modular_armor/head_body", "0.4 × 硬度 + 1");
        map.put("modular_armor/head_safe", "0.4 × 硬度 + 1");
        map.put("modular_armor/chest_body", "1.2 × 硬度 + 1");
        map.put("modular_armor/chest_guardian", "1.2 × 硬度 + 1");
        map.put("modular_armor/legs_body", "1.0 × 硬度 + 1");
        map.put("modular_armor/legs_agile", "1.0 × 硬度 + 1");
        map.put("modular_armor/feet_body", "0.4 × 硬度 + 1");
        map.put("modular_armor/feet_explorer", "0.4 × 硬度 + 1");
        return Collections.unmodifiableMap(map);
    }

    private static List<String> finishAccumulator(FormulaAccumulator accumulator) {
        List<String> lines = accumulator.render();
        if (lines.isEmpty()) lines.add(EMPTY_LINE);
        if (accumulator.materialExtras) lines.add(MATERIAL_EXTRA_LINE);
        return lines;
    }

    private static List<String> finishImprovementAccumulator(FormulaAccumulator accumulator) {
        List<String> lines = accumulator.render();
        if (lines.isEmpty()) lines.add(EMPTY_IMPROVEMENT_LINE);
        if (accumulator.materialExtras) lines.add(MATERIAL_EXTRA_LINE);
        return lines;
    }

    private static boolean materialHasInherentExtras(ResourceLocation[] materialPrefixes) {
        try {
            if (materialPrefixes == null || materialPrefixes.length == 0) return false;
            se.mickelus.tetra.data.DataManager manager = se.mickelus.tetra.data.DataManager.instance;
            if (manager == null || manager.materialData == null) return false;
            Map<ResourceLocation, MaterialData> materials = manager.materialData.getData();
            if (materials == null) return false;
            for (Map.Entry<ResourceLocation, MaterialData> entry : materials.entrySet()) {
                MaterialData data = entry.getValue();
                if (data == null) continue;
                boolean hasAttributes = data.attributes != null && !data.attributes.isEmpty();
                boolean hasEffects = data.effects != null && (!data.effects.levelMap.isEmpty() || !data.effects.efficiencyMap.isEmpty());
                if (!hasAttributes && !hasEffects) continue;
                String path = entry.getKey() == null ? "" : entry.getKey().m_135815_();
                for (ResourceLocation prefix : materialPrefixes) {
                    if (prefix == null) continue;
                    String prefixPath = prefix.m_135815_();
                    boolean match = prefixPath.endsWith("/") ? path.startsWith(prefixPath) : path.equals(prefixPath);
                    if (match) return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void collectVariant(VariantData variant, MaterialMultiplier extract, FormulaAccumulator accumulator) {
        collectVariant(variant, extract, accumulator, null);
    }

    private static void collectVariant(VariantData variant, MaterialMultiplier extract, FormulaAccumulator accumulator, Double exactIntegrityOverride) {
        collectAttributes(variant, extract, accumulator);
        collectEffects(variant, extract, accumulator);
        collectTools(variant, extract, accumulator);
        collectScalars(variant, extract, accumulator, exactIntegrityOverride);
    }

    private static void collectAttributes(VariantData variant, MaterialMultiplier extract, FormulaAccumulator accumulator) {
        LinkedHashMap<String, AttributeExpr> formulas = new LinkedHashMap<>();
        addAttributeModifiers(formulas, variant.attributes, null);
        if (extract != null) {
            addAttributeModifiers(formulas, extract.primaryAttributes, "硬度");
            addAttributeModifiers(formulas, extract.secondaryAttributes, "密度");
            addAttributeModifiers(formulas, extract.tertiaryAttributes, "柔韧度");
        }
        for (Map.Entry<String, AttributeExpr> entry : formulas.entrySet()) {
            String formula = entry.getValue().render();
            if (formula == null || formula.isEmpty() || "0".equals(formula)) continue;
            accumulator.addAttribute(entry.getKey(), formula);
        }
    }

    private static void addAttributeModifiers(Map<String, AttributeExpr> target, Multimap<Attribute, AttributeModifier> modifiers, String variableName) {
        if (modifiers == null || modifiers.isEmpty()) return;
        for (Map.Entry<Attribute, AttributeModifier> entry : modifiers.entries()) {
            Attribute attribute = entry.getKey();
            AttributeModifier modifier = entry.getValue();
            if (attribute == null || modifier == null) continue;
            double amount = modifier.m_22218_();
            if (Math.abs(amount) < 1e-9) continue;
            String id = attribute.m_22087_();
            AttributeExpr expression = target.computeIfAbsent(id, k -> new AttributeExpr());
            expression.add(amount, modifier.m_22217_(), variableName);
        }
    }

    private static void collectEffects(VariantData variant, MaterialMultiplier extract, FormulaAccumulator accumulator) {
        LinkedHashMap<String, EffectExpr> formulas = new LinkedHashMap<>();
        addEffectData(formulas, variant.effects, null);
        if (extract != null) {
            addEffectData(formulas, extract.primaryEffects, "硬度");
            addEffectData(formulas, extract.secondaryEffects, "密度");
            addEffectData(formulas, extract.tertiaryEffects, "柔韧度");
        }
        for (Map.Entry<String, EffectExpr> entry : formulas.entrySet()) {
            EffectExpr expression = entry.getValue();
            boolean hasLevel = !expression.level.isEmpty();
            boolean hasEfficiency = !expression.efficiency.isEmpty();
            boolean levelReduction = hasLevel && expression.level.isNonPositive();
            boolean efficiencyReduction = hasEfficiency && expression.efficiency.isNonPositive();
            boolean reduction = (hasLevel || hasEfficiency)
                    && (!hasLevel || levelReduction)
                    && (!hasEfficiency || efficiencyReduction);
            String level = hasLevel ? roundIfNeeded(reduction ? expression.level.negated() : expression.level) : null;
            String efficiency = hasEfficiency ? (reduction ? expression.efficiency.negated() : expression.efficiency).render() : null;
            if (level != null && "0".equals(level)) level = null;
            if (efficiency != null && "0".equals(efficiency)) efficiency = null;
            if (reduction) accumulator.markEffectReduction(entry.getKey());
            if (level != null) accumulator.addEffectLevel(entry.getKey(), level);
            if (efficiency != null) accumulator.addEffectEfficiency(entry.getKey(), efficiency);
        }
    }

    private static void addEffectData(Map<String, EffectExpr> target, EffectData data, String variableName) {
        if (data == null) return;
        addTierMapLevels(target, data, variableName);
    }

    private static void addTierMapLevels(Map<String, EffectExpr> target, EffectData data, String variableName) {
        for (Map.Entry<ItemEffect, Float> entry : data.levelMap.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            double value = entry.getValue();
            if (Math.abs(value) < 1e-9) continue;
            target.computeIfAbsent(entry.getKey().getKey(), k -> new EffectExpr()).level.add(value, variableName);
        }
        for (Map.Entry<ItemEffect, Float> entry : data.efficiencyMap.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            double value = entry.getValue();
            if (Math.abs(value) < 1e-9) continue;
            target.computeIfAbsent(entry.getKey().getKey(), k -> new EffectExpr()).efficiency.add(value, variableName);
        }
    }

    private static void collectTools(VariantData variant, MaterialMultiplier extract, FormulaAccumulator accumulator) {
        LinkedHashMap<String, ToolExpr> formulas = new LinkedHashMap<>();
        addToolData(formulas, variant.tools, null, null);
        if (extract != null) addToolData(formulas, extract.tools, "材料工具等级", "材料工具效率");
        for (Map.Entry<String, ToolExpr> entry : formulas.entrySet()) {
            ToolExpr expression = entry.getValue();
            String level = expression.level.isEmpty() ? null : roundIfNeeded(expression.level);
            String efficiency = expression.efficiency.isEmpty() ? null : expression.efficiency.render();
            if (level != null && "0".equals(level)) level = null;
            if (efficiency != null && "0".equals(efficiency)) efficiency = null;
            if (level != null) accumulator.addToolLevel(entry.getKey(), level);
            if (efficiency != null) accumulator.addToolEfficiency(entry.getKey(), efficiency);
        }
    }

    private static void addToolData(Map<String, ToolExpr> target, ToolData data, String levelVariable, String efficiencyVariable) {
        if (data == null) return;
        addToolMaps(target, data, levelVariable, efficiencyVariable);
    }

    private static void addToolMaps(Map<String, ToolExpr> target, ToolData data, String levelVariable, String efficiencyVariable) {
        for (Map.Entry<ToolAction, Float> entry : data.levelMap.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            double value = entry.getValue();
            if (Math.abs(value) < 1e-9) continue;
            target.computeIfAbsent(entry.getKey().name(), k -> new ToolExpr()).level.add(value, levelVariable);
        }
        for (Map.Entry<ToolAction, Float> entry : data.efficiencyMap.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            double value = entry.getValue();
            if (Math.abs(value) < 1e-9) continue;
            target.computeIfAbsent(entry.getKey().name(), k -> new ToolExpr()).efficiency.add(value, efficiencyVariable);
        }
    }

    private static void collectScalars(VariantData variant, MaterialMultiplier extract, FormulaAccumulator accumulator, Double exactIntegrityOverride) {
        int baseDurability = variant.durability;
        Float durabilityFactor = extract == null ? null : extract.durability;
        if (baseDurability != 0 || durabilityFactor != null) {
            AdditiveExpr expr = new AdditiveExpr();
            expr.add(baseDurability, null);
            if (durabilityFactor != null) expr.add(durabilityFactor, "材料耐久");
            if (!"0".equals(expr.render())) {
                String formula = expr.hasVariables() ? "round(" + expr.render() + ")" : expr.render();
                accumulator.addSpecial("耐久度", formula, 0);
            }
        }

        float baseDurabilityMultiplier = variant.durabilityMultiplier;
        Float durabilityMultiplierFactor = extract == null ? null : extract.durabilityMultiplier;
        if (Math.abs(baseDurabilityMultiplier - 1.0f) > 1e-6f || durabilityMultiplierFactor != null) {
            AdditiveExpr expr = new AdditiveExpr();
            expr.add(baseDurabilityMultiplier, null);
            if (durabilityMultiplierFactor != null) expr.add(durabilityMultiplierFactor, "材料耐久");
            if (!"0".equals(expr.render())) accumulator.addSpecial("耐久度倍率", expr.render(), 1);
        }

        int baseIntegrity = variant.integrity;
        Float integrityFactor = extract == null ? null : extract.integrity;
        if (exactIntegrityOverride != null && (integrityFactor == null || Math.abs(integrityFactor) < 1e-6f)) {
            double exact = exactIntegrityOverride;
            if (exact > 0) {
                accumulator.addSpecial("完整度提供", formatNumber(exact), 2);
            } else if (exact < 0) {
                accumulator.addSpecial("完整度占用", formatNumber(-exact), 3);
            }
        } else if (integrityFactor != null && Math.abs(integrityFactor) > 1e-6f) {
            boolean gain = integrityFactor > 0f;
            if (baseIntegrity >= 0 && gain) {
                String product = coefficientVariable(integrityFactor, "材料完整度收益");
                String value = baseIntegrity == 0 ? "round(" + product + ")" : formatNumber(baseIntegrity) + " + round(" + product + ")";
                accumulator.addSpecial("完整度提供", value, 2);
            } else if (baseIntegrity <= 0 && !gain) {
                String product = coefficientVariable(Math.abs(integrityFactor.doubleValue()), "材料完整度占用");
                int baseCost = -baseIntegrity;
                String value = baseCost == 0 ? "round(" + product + ")" : formatNumber(baseCost) + " + round(" + product + ")";
                accumulator.addSpecial("完整度占用", value, 3);
            } else {
                String variable = gain ? "材料完整度收益" : "材料完整度占用";
                String product = coefficientVariable(Math.abs(integrityFactor.doubleValue()), variable);
                String value = gain
                        ? formatNumber(baseIntegrity) + " + round(" + product + ")"
                        : formatNumber(baseIntegrity) + " - round(" + product + ")";
                accumulator.addSpecial("完整度", value, 2);
            }
        } else if (baseIntegrity > 0) {
            accumulator.addSpecial("完整度提供", formatNumber(baseIntegrity), 2);
        } else if (baseIntegrity < 0) {
            accumulator.addSpecial("完整度占用", formatNumber(-baseIntegrity), 3);
        }

        int baseMagic = variant.magicCapacity;
        Float magicFactor = extract == null ? null : extract.magicCapacity;
        if (baseMagic != 0 || magicFactor != null) {
            AdditiveExpr expr = new AdditiveExpr();
            expr.add(baseMagic, null);
            if (magicFactor != null) expr.add(magicFactor, "材料魔法容量");
            if (!"0".equals(expr.render())) {
                String formula = expr.hasVariables() ? "round(" + expr.render() + ")" : expr.render();
                accumulator.addSpecial("魔法容量", formula, 4);
            }
        }
    }

    private static String roundIfNeeded(AdditiveExpr expression) {
        String raw = expression.render();
        if (expression.isEmpty() || "0".equals(raw)) return raw;
        if (!expression.hasVariables() && expression.isIntegerConstant()) return raw;
        return "round(" + raw + ")";
    }

    private static String coefficientVariable(double coefficient, String variable) {
        if (Math.abs(coefficient - 1.0) < 1e-9) return variable;
        if (Math.abs(coefficient + 1.0) < 1e-9) return "-" + variable;
        return formatNumber(Math.abs(coefficient)) + " × " + variable;
    }

    private static String formatNumber(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "0";
        if (Math.abs(value) < 1e-9) return "0";
        double rounded = Math.rint(value);
        if (Math.abs(value - rounded) < 1e-6) return Long.toString((long) rounded);
        BigDecimal decimal = BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        return decimal.toPlainString();
    }

    private static String attributeDisplayName(String descriptionId) {
        String translated = translate(descriptionId);
        if (translated != null) return translated;
        String lower = descriptionId.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : ATTRIBUTE_NAMES.entrySet()) {
            if (lower.contains(entry.getKey())) return entry.getValue();
        }
        return descriptionId;
    }

    private static String effectDisplayName(String effectKey) {
        try {
            String[] info = FormulaCompat.effectInfo(effectKey);
            if (info != null) {
                if (info.length > 0 && info[0] != null && !info[0].isEmpty()) {
                    String translatedLabel = translate(info[0]);
                    if (translatedLabel != null) return translatedLabel;
                }
                if (info.length > 1 && info[1] != null && !info[1].isEmpty()) return info[1];
            }
        } catch (Throwable ignored) {
        }
        String translated = translate("tetra.stats." + effectKey);
        if (translated == null) translated = translate("tetra.stats.tool." + effectKey);
        if (translated != null) return translated;
        String mapped = EFFECT_NAMES.get(effectKey);
        return mapped != null ? mapped : effectKey;
    }

    private static String toolDisplayName(String actionKey) {
        String mapped = TOOL_NAMES.get(actionKey);
        return mapped != null ? mapped : actionKey;
    }

    private static String translate(String key) {
        if (key == null || key.isEmpty()) return null;
        try {
            String translated = Component.m_237115_(key).getString();
            if (translated != null && !translated.isEmpty() && !key.equals(translated)) return translated;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String stripNamespace(String key) {
        if (key == null) return null;
        String normalized = key.trim().replace('\\', '/');
        int colon = normalized.indexOf(':');
        if (colon >= 0) normalized = normalized.substring(colon + 1);
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        return normalized;
    }

    private static String joinValues(Collection<String> values) {
        return String.join(" 或 ", values);
    }

    private static final class ModuleSnapshot {
        final String canonicalKey;
        final VariantData[] variants;

        ModuleSnapshot(String canonicalKey, VariantData[] variants) {
            this.canonicalKey = canonicalKey;
            this.variants = variants;
        }
    }

    private static final class SchematicSnapshot {
        final String path;
        final String key;
        final String localizationKey;
        final OutcomeDefinition[] outcomes;

        SchematicSnapshot(String path, String key, String localizationKey, OutcomeDefinition[] outcomes) {
            this.path = path;
            this.key = key;
            this.localizationKey = localizationKey;
            this.outcomes = outcomes;
        }
    }

    private static final class ImprovementSnapshot {
        final String key;
        final ImprovementData data;
        final MaterialMultiplier extract;
        final ResourceLocation[] materialPrefixes;

        ImprovementSnapshot(String key, ImprovementData data, MaterialMultiplier extract, ResourceLocation[] materialPrefixes) {
            this.key = key;
            this.data = data;
            this.extract = extract;
            this.materialPrefixes = materialPrefixes;
        }

        int level() {
            return data == null ? 0 : data.level;
        }
    }

    private static final class SchematicImprovement {
        final String improvementKey;
        final int level;

        SchematicImprovement(String improvementKey, int level) {
            this.improvementKey = improvementKey;
            this.level = level;
        }
    }

    private static final class EffectExpr {
        final AdditiveExpr level = new AdditiveExpr();
        final AdditiveExpr efficiency = new AdditiveExpr();
    }

    private static final class ToolExpr {
        final AdditiveExpr level = new AdditiveExpr();
        final AdditiveExpr efficiency = new AdditiveExpr();
    }

    private static final class AdditiveExpr {
        double constant = 0.0;
        final LinkedHashMap<String, Double> variables = new LinkedHashMap<>();

        void add(double value, String variableName) {
            if (Math.abs(value) < 1e-9) return;
            if (variableName == null || variableName.isEmpty()) {
                constant += value;
            } else {
                variables.merge(variableName, value, Double::sum);
            }
        }

        boolean isEmpty() {
            if (Math.abs(constant) >= 1e-9) return false;
            for (double value : variables.values()) {
                if (Math.abs(value) >= 1e-9) return false;
            }
            return true;
        }

        boolean isNonPositive() {
            if (constant > 1e-9) return false;
            for (double value : variables.values()) {
                if (value > 1e-9) return false;
            }
            return true;
        }

        AdditiveExpr negated() {
            AdditiveExpr result = new AdditiveExpr();
            result.constant = -constant;
            for (Map.Entry<String, Double> entry : variables.entrySet()) {
                result.variables.put(entry.getKey(), -entry.getValue());
            }
            return result;
        }

        boolean hasVariables() {
            for (double value : variables.values()) {
                if (Math.abs(value) >= 1e-9) return true;
            }
            return false;
        }

        boolean isIntegerConstant() {
            if (hasVariables()) return false;
            return Math.abs(constant - Math.rint(constant)) < 1e-6;
        }

        int termCount() {
            int count = Math.abs(constant) >= 1e-9 ? 1 : 0;
            for (double value : variables.values()) {
                if (Math.abs(value) >= 1e-9) count++;
            }
            return count;
        }

        String render() {
            StringBuilder builder = new StringBuilder();
            boolean first = true;
            if (Math.abs(constant) >= 1e-9) {
                appendTerm(builder, constant, null, true);
                first = false;
            }
            for (Map.Entry<String, Double> entry : variables.entrySet()) {
                double coefficient = entry.getValue();
                if (Math.abs(coefficient) < 1e-9) continue;
                appendTerm(builder, coefficient, entry.getKey(), first);
                first = false;
            }
            if (first) return "0";
            return builder.toString();
        }

        private static void appendTerm(StringBuilder builder, double signedValue, String variableName, boolean first) {
            boolean negative = signedValue < 0.0;
            double magnitude = Math.abs(signedValue);
            if (first) {
                if (negative) builder.append("-");
            } else {
                builder.append(negative ? " - " : " + ");
            }
            if (Math.abs(magnitude - 1.0) < 1e-9) {
                if (variableName != null) {
                    builder.append(variableName);
                } else {
                    builder.append("1");
                }
            } else {
                builder.append(formatNumber(magnitude));
                if (variableName != null) builder.append(" × ").append(variableName);
            }
        }
    }

    private static final class AttributeExpr {
        double constant = 0.0;
        final LinkedHashMap<String, Double> variables = new LinkedHashMap<>();
        double fixedMultiplier = 1.0;
        final List<String> variableMultipliers = new ArrayList<>();

        void add(double amount, AttributeModifier.Operation operation, String variableName) {
            if (operation == AttributeModifier.Operation.ADDITION) {
                if (variableName == null) {
                    constant += amount;
                } else {
                    variables.merge(variableName, amount, Double::sum);
                }
            } else if (variableName == null) {
                fixedMultiplier *= 1.0 + amount;
            } else {
                boolean negative = amount < 0.0;
                double magnitude = Math.abs(amount);
                StringBuilder builder = new StringBuilder("(1 ");
                builder.append(negative ? "- " : "+ ");
                if (Math.abs(magnitude - 1.0) < 1e-9) {
                    builder.append(variableName);
                } else {
                    builder.append(formatNumber(magnitude)).append(" × ").append(variableName);
                }
                builder.append(")");
                variableMultipliers.add(builder.toString());
            }
        }

        String render() {
            AdditiveExpr additive = new AdditiveExpr();
            additive.constant = constant;
            additive.variables.putAll(variables);
            boolean hasAdditive = !additive.isEmpty();
            boolean hasMultiplier = Math.abs(fixedMultiplier - 1.0) > 1e-9 || !variableMultipliers.isEmpty();
            if (!hasAdditive && !hasMultiplier) return "";
            StringBuilder builder = new StringBuilder();
            if (hasAdditive) {
                String base = additive.render();
                if (hasMultiplier && additive.termCount() > 1) {
                    builder.append("(").append(base).append(")");
                } else {
                    builder.append(base);
                }
            } else {
                builder.append("基础值");
            }
            if (Math.abs(fixedMultiplier - 1.0) > 1e-9) {
                builder.append(" × ").append(formatNumber(fixedMultiplier));
            }
            for (String multiplier : variableMultipliers) {
                builder.append(" × ").append(multiplier);
            }
            return builder.toString();
        }
    }

    private static final class FormulaAccumulator {
        final LinkedHashMap<String, LinkedHashSet<String>> attributes = new LinkedHashMap<>();
        final LinkedHashMap<String, LinkedHashSet<String>> effectLevels = new LinkedHashMap<>();
        final LinkedHashMap<String, LinkedHashSet<String>> effectEfficiencies = new LinkedHashMap<>();
        final LinkedHashMap<String, LinkedHashSet<String>> toolLevels = new LinkedHashMap<>();
        final LinkedHashMap<String, LinkedHashSet<String>> toolEfficiencies = new LinkedHashMap<>();
        final LinkedHashMap<String, SpecialEntry> specials = new LinkedHashMap<>();
        final LinkedHashSet<String> effectReductions = new LinkedHashSet<>();
        boolean materialExtras = false;

        void addAttribute(String id, String formula) {
            attributes.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(formula);
        }

        void addEffectLevel(String key, String formula) {
            effectLevels.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(formula);
        }

        void addEffectEfficiency(String key, String formula) {
            effectEfficiencies.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(formula);
        }

        void markEffectReduction(String key) {
            effectReductions.add(key);
        }

        void addToolLevel(String key, String formula) {
            toolLevels.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(formula);
        }

        void addToolEfficiency(String key, String formula) {
            toolEfficiencies.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(formula);
        }

        void addSpecial(String label, String formula, int priority) {
            SpecialEntry entry = specials.computeIfAbsent(label, k -> new SpecialEntry(label, priority));
            entry.formulas.add(formula);
        }

        List<String> render() {
            List<String> lines = new ArrayList<>();
            for (Map.Entry<String, LinkedHashSet<String>> entry : attributes.entrySet()) {
                lines.add("§e" + attributeDisplayName(entry.getKey()) + "§7 = §f" + joinValues(entry.getValue()));
            }
            LinkedHashSet<String> effectKeys = new LinkedHashSet<>();
            effectKeys.addAll(effectLevels.keySet());
            effectKeys.addAll(effectEfficiencies.keySet());
            for (String key : effectKeys) {
                Collection<String> levels = effectLevels.get(key);
                Collection<String> efficiencies = effectEfficiencies.get(key);
                String name = effectDisplayName(key);
                if (effectReductions.contains(key)) name += "（降低）";
                if (levels != null && efficiencies != null) {
                    lines.add("§e" + name + "§7：等级 = §f" + joinValues(levels) + "§7，效率 = §f" + joinValues(efficiencies));
                } else if (levels != null) {
                    lines.add("§e" + name + "§7 = §f" + joinValues(levels));
                } else if (efficiencies != null) {
                    lines.add("§e" + name + "§7：效率 = §f" + joinValues(efficiencies));
                }
            }
            LinkedHashSet<String> toolKeys = new LinkedHashSet<>();
            toolKeys.addAll(toolLevels.keySet());
            toolKeys.addAll(toolEfficiencies.keySet());
            for (String key : toolKeys) {
                Collection<String> levels = toolLevels.get(key);
                Collection<String> efficiencies = toolEfficiencies.get(key);
                String name = toolDisplayName(key);
                if (levels != null && efficiencies != null) {
                    lines.add("§e" + name + "§7：等级 = §f" + joinValues(levels) + "§7，效率 = §f" + joinValues(efficiencies));
                } else if (levels != null) {
                    lines.add("§e" + name + "§7：等级 = §f" + joinValues(levels));
                } else if (efficiencies != null) {
                    lines.add("§e" + name + "§7：效率 = §f" + joinValues(efficiencies));
                }
            }
            if (!specials.isEmpty()) {
                List<SpecialEntry> ordered = new ArrayList<>(specials.values());
                ordered.sort(Comparator.comparingInt(entry -> entry.priority));
                for (SpecialEntry entry : ordered) {
                    lines.add("§e" + entry.label + "§7 = §f" + joinValues(entry.formulas));
                }
            }
            return lines;
        }
    }

    private static final class SpecialEntry {
        final String label;
        final int priority;
        final LinkedHashSet<String> formulas = new LinkedHashSet<>();

        SpecialEntry(String label, int priority) {
            this.label = label;
            this.priority = priority;
        }
    }

    private static Map<String, String> createEffectNames() {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        map.put("multishot", "多重射击");
        map.put("spread", "散布");
        map.put("overbowed", "过弓");
        map.put("zoom", "缩放");
        map.put("focus", "专注");
        map.put("focusEcho", "回响专注");
        map.put("unstable", "失稳");
        map.put("velocity", "弹速");
        map.put("suspend", "悬停");
        map.put("shieldbreaker", "破盾");
        map.put("denailing", "拔钉");
        map.put("extraction", "范围采集");
        map.put("strikingHoe", "锄击");
        map.put("sweepingStrike", "横扫打击");
        map.put("sweeping", "横扫");
        map.put("planarSweep", "平面横扫");
        map.put("unboundExtraction", "无界采集");
        map.put("sculkTaint", "幽匿侵蚀");
        map.put("blocking", "格挡");
        map.put("blockingReflect", "弹反");
        map.put("bashing", "盾击");
        map.put("piercing", "穿透");
        map.put("piercingHarvest", "穿透采集");
        map.put("throwable", "投掷");
        map.put("counterweight", "配重");
        map.put("quickStrike", "快速打击");
        map.put("truesweep", "真实横扫");
        map.put("howling", "风啸");
        map.put("strikingCut", "斩击");
        map.put("jab", "刺击");
        map.put("strikingPickaxe", "镐击");
        map.put("booster", "助推");
        map.put("potionSlot", "药水槽");
        map.put("quiverSlot", "箭袋槽");
        map.put("storageSlot", "储物槽");
        map.put("quickSlot", "快捷槽");
        map.put("suspendSelf", "自悬停");
        map.put("tetra_spell_book:spell_arrow", "法术箭矢");
        map.put("snowWalker", "雪地行走");
        map.put("insulating", "隔热");
        map.put("elytra", "鞘翅");
        map.put("harvestSpeed", "采集速度");
        map.put("waterBreathing", "水下呼吸");
        map.put("undeadStealth", "亡灵隐匿");
        map.put("netherStealth", "下界隐匿");
        map.put("arthropodStealth", "节肢隐匿");
        map.put("dampenFall", "缓降");
        map.put("criticalStrike", "暴击");
        map.put("stabilizing", "稳定");
        map.put("fierySelf", "自燃");
        map.put("enderReverb", "末影回响");
        map.put("unbreaking", "耐久");
        map.put("armorPenetration", "破甲");
        map.put("crushing", "粉碎");
        map.put("skewering", "穿刺");
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> createAttributeNames() {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        map.put("armor_toughness", "护甲韧性");
        map.put("ability_damage", "技能伤害");
        map.put("ability_cooldown", "技能冷却");
        map.put("attack_damage", "攻击伤害");
        map.put("attack_speed", "攻击速度");
        map.put("movement_speed", "移动速度");
        map.put("attack_range", "攻击距离");
        map.put("reach_distance", "触及距离");
        map.put("step_height_addition", "台阶高度");
        map.put("swim_speed", "游泳速度");
        map.put("draw_speed", "拉弓时间");
        map.put("draw_strength", "拉弓力量");
        map.put("energy_harvest_cost", "采集能耗");
        map.put("energy_attack_cost", "攻击能耗");
        map.put("energy_item_use_cost", "使用能耗");
        map.put("energy_armor", "主动护甲");
        map.put("energy_toughness", "主动韧性");
        map.put("cast_time_reduction", "施法时间缩减");
        map.put("cooldown_reduction", "冷却缩减");
        map.put("dodge_strength", "闪避强度");
        map.put("spell_damage", "法术伤害");
        map.put("spell_power", "法术强度");
        map.put("mana_regen", "魔力回复");
        map.put("max_mana", "最大魔力");
        map.put("agility", "灵巧");
        map.put("stealth", "隐匿");
        map.put("cold_res", "抗寒");
        map.put("heat_res", "抗热");
        map.put("armor", "护甲");
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> createToolNames() {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        map.put("axe_dig", "斧挖掘");
        map.put("pickaxe_dig", "镐挖掘");
        map.put("shovel_dig", "锹挖掘");
        map.put("hoe_dig", "锄挖掘");
        map.put("hammer_dig", "锤破碎");
        map.put("axe_strip", "斧去皮");
        map.put("axe_scrape", "斧刮削");
        map.put("axe_wax_off", "斧除蜡");
        map.put("shovel_flatten", "锹铲平");
        map.put("dowse", "探水");
        map.put("cut", "切割");
        map.put("pry", "撬动");
        map.put("till", "耕地");
        return Collections.unmodifiableMap(map);
    }
}