# tetra信息显示（Tetra Info Display）

面向 Minecraft Forge 1.20.1 的 Tetra 信息显示模组，为 Tetra 的部件、图纸、升级和材料物品补充公式说明与属性提示。

作者：baimor

## 功能

### 部件、图纸与升级描述公式

- 按 Tetra 运行时模块数据，自动为部件、图纸与升级描述追加受影响属性和计算公式说明。
- 配置中的手动条目优先于自动生成内容，可单独覆盖或移除某个翻译键的公式。
- 对长描述做自动换行与界面适配，避免在工作台和全息台界面中超出显示范围。
- 同时安装 `free_tetra` 时，会通过可选兼容读取其扩展效果信息；单独安装本模组时不依赖 `free_tetra`。

### 材料悬停属性

- 鼠标悬停在 Tetra 材料物品上时显示提示：`[Shift] 查看 Tetra 材料属性`。
- 按住 Shift 后显示材料核心属性（硬度、密度、柔韧度，耐久、完整度、魔法容量，工具等级、采掘效率）、附加效果、材料特性和改进词条。
- 灵魂类材料直接显示用途说明，不要求按住 Shift，也不显示常规数值。
- 与 `free_tetra` 同时加载时，材料提示交由 `free_tetra` 处理，本模组跳过重复追加，避免出现两份相同信息。

## 环境要求

- Minecraft 1.20.1
- Forge 47 及以上（构建环境为 Forge 1.20.1-47.4.29）
- Tetra 6.12 及以上（构建环境为 Tetra 1.20.1-6.17.1）
- Java 17

## 安装

1. 安装 Minecraft 1.20.1、Forge 47 和 Tetra。
2. 将 `tetra信息显示.jar` 放入游戏实例的 `mods` 文件夹。
3. 启动游戏。

## 配置

首次启动后会自动生成：

`config/tetra_info_display/part_formulas.json`

示例结构：

```json
{
  "enabled": true,
  "auto": true,
  "entries": {
    "tetra.module.sword/counterweight.description": [
      "§7影响属性：§e攻击速度",
      "§7配重加成 = §fmax(0, 0.15 − 0.05 × |配重等级 − 完整度占用|)",
      "§7配重等级 = §fround(2 × 配重材料密度)，多来源累加",
      "§7完整度占用 = §f整件工具加总"
    ]
  }
}
```

- `enabled`：总开关，`false` 时不再向描述追加公式。
- `auto`：自动生成开关；开启时会为 `entries` 中未手动配置的条目自动生成公式。
- `entries`：手动公式条目，键为翻译键，值为文本行数组；支持 `§` 颜色代码，手动条目优先级高于自动生成。

## 兼容性

- 单独安装即可使用公式显示和材料属性提示。
- 与 `free_tetra` 同时安装时不会重复显示材料提示；公式生成会尝试读取 `free_tetra` 的扩展效果定义，使扩展效果也能显示正确名称和说明。

## 项目结构

```text
tetra信息显示-1.20.1-1.0.0-源码/
  src/com/baimor/tetrainfo/     Java 源码
  resources/                    模组元数据、Mixin 配置与图标
  build.ps1                     本地构建脚本
tetra信息显示.jar               构建产物
README.md
```

主要标识：

- Mod ID：`tetra_info_display`
- 主类：`com.baimor.tetrainfo.TetraInfoMod`
- Mixin 配置：`tetra_info_display.mixins.json`

## 构建

在 Windows + JDK 17 环境中，根据本机游戏目录修改 `build.ps1` 顶部的依赖路径后运行：

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

构建脚本会将 `tetra信息显示.jar` 输出到源码目录的上一级。

## 许可

MIT License