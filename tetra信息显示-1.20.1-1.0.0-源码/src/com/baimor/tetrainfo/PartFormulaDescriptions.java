package com.baimor.tetrainfo;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 部件描述公式注解：按语言键给部件/图纸描述追加公式说明，数据保存在 config/tetra_info_display/part_formulas.json。
// 配置中的手动条目优先；其余部件描述默认按运行时模块数据自动生成公式。
public final class PartFormulaDescriptions {
    private PartFormulaDescriptions() {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String FILE_NAME = "part_formulas.json";
    private static final String MODULE_PREFIX = "tetra.module.";
    private static final String MODULE_SUFFIX = ".description";
    private static final String SCHEMATIC_PREFIX = "tetra/schematic/";
    private static final String SCHEMATIC_SUFFIX = ".description";

    private static boolean loaded = false;
    private static boolean enabled = true;
    private static boolean autoGenerate = true;
    private static Map<String, List<String>> entries = Collections.emptyMap();
    private static Map<String, String> suffixCache = Collections.emptyMap();

    public static synchronized void init() {
        loadConfig(true);
    }

    public static synchronized void reload() {
        loadConfig(false);
    }

    // 获取某语言键对应的追加文本（包含前置空行）；无公式或未启用时返回 null。
    public static synchronized String getSuffix(String key) {
        if (key == null) return null;
        ensureLoaded();
        if (!enabled) return null;
        try {
            String explicit = suffixCache.get(key);
            if (explicit != null) return explicit;
            if (autoGenerate) {
                List<String> generated = PartFormulaGenerator.getGeneratedLines(key);
                if (generated != null && !generated.isEmpty()) {
                    return "\n" + String.join("\n", generated);
                }
            }
        } catch (Throwable t) {
            return null;
        }
        return null;
    }

    public static synchronized boolean hasFormula(String translationKey) {
        if (translationKey == null) return false;
        ensureLoaded();
        if (!enabled) return false;
        if (entries.containsKey(translationKey)) return true;
        if (!autoGenerate) return false;
        try {
            List<String> generated = PartFormulaGenerator.getGeneratedLines(translationKey);
            return generated != null && !generated.isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    public static synchronized boolean isAutoGenerate() {
        ensureLoaded();
        return autoGenerate;
    }

    public static synchronized void setAutoGenerate(boolean value) {
        ensureLoaded();
        autoGenerate = value;
        saveConfig();
    }

    // 为任意翻译键设置公式行；lines 为 null 或空列表时移除该键。
    public static synchronized void setFormulaLines(String translationKey, List<String> lines) {
        ensureLoaded();
        if (translationKey == null || translationKey.trim().isEmpty()) return;
        LinkedHashMap<String, List<String>> copy = new LinkedHashMap<>(entries);
        if (lines == null || lines.isEmpty()) {
            copy.remove(translationKey);
        } else {
            copy.put(translationKey, immutableLines(lines));
        }
        applyEntries(copy);
        saveConfig();
    }

    public static synchronized void removeFormulaLines(String translationKey) {
        if (translationKey == null) return;
        setFormulaLines(translationKey, null);
    }

    // 按部件路径同时写入模块描述与图纸描述（例如 sword/counterweight）。
    public static synchronized void setModuleFormulaLines(String moduleKey, List<String> lines) {
        ensureLoaded();
        String normalized = normalizeModuleKey(moduleKey);
        if (normalized == null) return;
        LinkedHashMap<String, List<String>> copy = new LinkedHashMap<>(entries);
        String moduleTranslationKey = moduleDescriptionKey(normalized);
        String schematicTranslationKey = schematicDescriptionKey(normalized);
        if (lines == null || lines.isEmpty()) {
            copy.remove(moduleTranslationKey);
            copy.remove(schematicTranslationKey);
        } else {
            List<String> safeLines = immutableLines(lines);
            copy.put(moduleTranslationKey, safeLines);
            copy.put(schematicTranslationKey, safeLines);
        }
        applyEntries(copy);
        saveConfig();
    }

    public static synchronized void removeModuleFormulaLines(String moduleKey) {
        setModuleFormulaLines(moduleKey, null);
    }

    public static synchronized Map<String, List<String>> getEntries() {
        ensureLoaded();
        LinkedHashMap<String, List<String>> copy = new LinkedHashMap<>();
        entries.forEach((key, lines) -> copy.put(key, Collections.unmodifiableList(new ArrayList<>(lines))));
        return Collections.unmodifiableMap(copy);
    }

    public static Path configPath() {
        return FMLPaths.CONFIGDIR.get().resolve(TetraInfoMod.MODID).resolve(FILE_NAME);
    }

    private static void ensureLoaded() {
        if (!loaded) loadConfig(true);
    }

    private static void loadConfig(boolean createIfMissing) {
        try {
            Path path = configPath();
            if (!Files.exists(path)) {
                enabled = true;
                autoGenerate = true;
                applyEntries(defaultEntries());
                loaded = true;
                if (createIfMissing) saveConfig();
                return;
            }
            String text = Files.readString(path, StandardCharsets.UTF_8);
            JsonElement rootEl = JsonParser.parseString(text);
            if (rootEl == null || !rootEl.isJsonObject()) {
                throw new IllegalStateException("根节点不是 JSON 对象");
            }
            JsonObject root = rootEl.getAsJsonObject();
            boolean nextEnabled = true;
            if (root.has("enabled") && root.get("enabled").isJsonPrimitive()) {
                nextEnabled = root.get("enabled").getAsBoolean();
            }
            boolean nextAuto = true;
            if (root.has("auto") && root.get("auto").isJsonPrimitive()) {
                nextAuto = root.get("auto").getAsBoolean();
            }
            LinkedHashMap<String, List<String>> nextEntries = new LinkedHashMap<>();
            if (root.has("entries") && root.get("entries").isJsonObject()) {
                for (Map.Entry<String, JsonElement> item : root.getAsJsonObject("entries").entrySet()) {
                    String key = item.getKey();
                    if (key == null || key.trim().isEmpty()) continue;
                    JsonElement value = item.getValue();
                    List<String> lines = new ArrayList<>();
                    if (value != null && value.isJsonArray()) {
                        JsonArray array = value.getAsJsonArray();
                        for (JsonElement lineEl : array) {
                            if (lineEl != null && lineEl.isJsonPrimitive()) lines.add(lineEl.getAsString());
                        }
                    } else if (value != null && value.isJsonPrimitive()) {
                        lines.add(value.getAsString());
                    }
                    if (!lines.isEmpty()) nextEntries.put(key, immutableLines(lines));
                }
            }
            enabled = nextEnabled;
            autoGenerate = nextAuto;
            applyEntries(nextEntries);
            loaded = true;
        } catch (Throwable t) {
            System.out.println("[tetra_info_display] 读取 part_formulas.json 失败，暂用内置公式: " + t);
            enabled = true;
            autoGenerate = true;
            applyEntries(defaultEntries());
            loaded = true;
        }
    }

    private static void saveConfig() {
        try {
            Path path = configPath();
            if (path.getParent() != null) Files.createDirectories(path.getParent());
            JsonObject root = new JsonObject();
            root.addProperty("enabled", enabled);
            root.addProperty("auto", autoGenerate);
            JsonObject entriesObj = new JsonObject();
            for (Map.Entry<String, List<String>> item : entries.entrySet()) {
                JsonArray array = new JsonArray();
                for (String line : item.getValue()) array.add(line);
                entriesObj.add(item.getKey(), array);
            }
            root.add("entries", entriesObj);
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            System.out.println("[tetra_info_display] 保存 part_formulas.json 失败: " + t);
        }
    }

    private static void applyEntries(Map<String, List<String>> nextEntries) {
        LinkedHashMap<String, List<String>> safeEntries = new LinkedHashMap<>();
        LinkedHashMap<String, String> safeSuffixes = new LinkedHashMap<>();
        if (nextEntries != null) {
            for (Map.Entry<String, List<String>> item : nextEntries.entrySet()) {
                String key = item.getKey();
                List<String> lines = item.getValue();
                if (key == null || key.trim().isEmpty() || lines == null || lines.isEmpty()) continue;
                List<String> safeLines = immutableLines(lines);
                safeEntries.put(key, safeLines);
                safeSuffixes.put(key, "\n" + String.join("\n", safeLines));
            }
        }
        entries = Collections.unmodifiableMap(safeEntries);
        suffixCache = Collections.unmodifiableMap(safeSuffixes);
    }

    private static List<String> immutableLines(List<String> lines) {
        List<String> copy = new ArrayList<>();
        for (String line : lines) {
            if (line != null) copy.add(line);
        }
        return Collections.unmodifiableList(copy);
    }

    private static String normalizeModuleKey(String moduleKey) {
        if (moduleKey == null) return null;
        String normalized = moduleKey.trim().replace('\\', '/');
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        return normalized.isEmpty() ? null : normalized;
    }

    private static String moduleDescriptionKey(String moduleKey) {
        return MODULE_PREFIX + moduleKey + MODULE_SUFFIX;
    }

    private static String schematicDescriptionKey(String moduleKey) {
        return SCHEMATIC_PREFIX + moduleKey + SCHEMATIC_SUFFIX;
    }

    private static Map<String, List<String>> defaultEntries() {
        LinkedHashMap<String, List<String>> result = new LinkedHashMap<>();
        List<String> counterweight = Collections.unmodifiableList(Arrays.asList(
                "§7影响属性：§e攻击速度",
                "§7配重加成 = §fmax(0, 0.15 − 0.05 × |配重等级 − 完整度占用|)",
                "§7配重等级 = §fround(2 × 配重材料密度)，多来源累加",
                "§7完整度占用 = §f整件工具加总"
        ));
        result.put(moduleDescriptionKey("sword/counterweight"), counterweight);
        result.put(schematicDescriptionKey("sword/counterweight"), counterweight);
        return result;
    }
}