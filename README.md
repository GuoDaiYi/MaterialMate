<div align="center">

# 材小管 · MaterialMate

**面向 3D 打印工作室与校园创客社团的离线耗材库存管理 Android App**

极简、离线、开箱即用 —— 专注「登记入库」「消耗登记」「库存与料盘管理」「数据统计」四件事。

[![Latest Release](https://img.shields.io/github/v/release/GuoDaiYi/MaterialMate?color=00676B&label=Release)](https://github.com/GuoDaiYi/MaterialMate/releases/latest)
[![Min SDK](https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![License: MIT](https://img.shields.io/badge/License-MIT-8C4E22.svg)](./LICENSE)

[下载最新安装包 (Releases)](https://github.com/GuoDaiYi/MaterialMate/releases/latest) · [产品需求文档 (PRD)](./PRD.md) · [反馈问题 (Issues)](https://github.com/GuoDaiYi/MaterialMate/issues)

</div>

---

## ✨ 项目亮点

- **🔒 100% 离线与隐私优先**：无账号、无联网权限、无云端上传，全部数据保存在本机应用沙箱；支持口令加密 `.mmbak`（AES-256-GCM + PBKDF2-HMAC-SHA256）离线导出与跨设备恢复。
- **🎨 Tactile Workshop 视觉体系**：松绿主色 + 暖赭辅色 + 微暖工坊灰底，全面启用 `tnum` 等宽数字对齐；完整支持**浅色 / 深色 / 跟随系统**与 1.3× 大字体适配。
- **🧵 写实六窗计量料盘 & 多色丝绸支持**：手绘 Canvas 六窗同心筋条料盘，实时按角度渲染剩余比例；支持双色 / 三色 Silk 丝绸耗材与自定义 HEX 取色。
- **📊 丝滑原生数据动效**：消耗总览支持 7 天 / 30 天 / 3 个月 / 6 个月 / 1 年与用量 / 金额切换：**仅下方图表区以 300ms 常规横向滑动进出，上方总用量、折合金额、日均与较前变化徽标保留 300ms 纵向滚轮原动画**；点击柱条、颜色或价格卡片可下钻至全屏二级详情。
- **🛡️ 严谨的数据完整性**：Room Schema v16 完整无损迁移链（`v1 → v16`）、SQLite 触发器自动维护日汇总与修订号、不可篡改的追加式 `stock_event` 库存事件账本、SQL 下推检索与有界 Keyset 分页。

---

## 📱 核心功能

| 模块 | 核心能力 |
|---|---|
| **登记入库** | 一屏零滚动录入表单：顶部实时料盘铭牌预览卡、品牌 / 种类 / 子项 / 颜色（支持 Silk 1–3 色与自定义取色）、单卷重量快捷胶囊（含 `0.05–20 kg` 自定义）、卷数步进器（1–99）、单价 / 总价双向自动互算、批量料盘分配，自动生成规范单号（如 `261218-BAM-RDGD-PLA-Silk-01`）。常规字体下卡片随可用高度自适应伸展，底部保留 8dp 呼吸间距、备注所在卡片不再贴住结算条；大字体时保留纵向滚动兜底。 |
| **消耗登记** | 顶部松绿渐变「今日消耗」Hero 看板（克数 + 折合花费 + 今日笔数）；底部抽屉按颜色 / 品牌 / 种类快速筛选耗材（唯一命中一步直达数量页）；支持快捷克数 / 用尽 / 精确输入、未拆封无盘自动引导绑定、Snackbar 一键撤回；一级列表按日分组展示全部消耗记录，支持就地调整与事务安全删除。 |
| **库存 & 料盘** | 「耗材 / 料盘」顶部滑动切换；紧凑 4 指标概览条 + 胶囊搜索 + 状态筛选；按规格分组折叠吸顶展示写实料盘与剩余克数；单卷支持五态流转（未拆封 / 已使用 / 已用尽 / 已废弃 / 散盘）、编辑信息、绑定与退绑实体料盘、整组管理。 |
| **数据统计** | 三张核心看板：① **颜色库存**（一行 5 色竖条网格，千克数量最多保留两位小数并去掉末尾 0（整数不带小数点、一位有效小数只显示一位），点按进入全屏颜色库存详情）；② **消耗总览**（5 档时间窗口 + 上方数值组原纵向滚轮 / 下方图表区常规横向滑动 + 日均与较前期对比 + 点柱查看明细抽屉）；③ **价格走势**（等宽吸附卡片 + 按天/月自适应折线 + 全屏采购记录详情页）。 |
| **设置 & 备份** | 顶部「外观主题」三段切换；五大字典（品牌 / 种类 / 子项 / 颜色 / 料盘种类）统一分组折叠维护，改名自动同步历史记录；本机口令加密 `.mmbak` 备份导出与事务原子恢复（兼容历史 schema v13–v16 备份升级导入）。 |

---

## 🏗️ 架构与技术栈

| 层次 | 技术与实现 |
|---|---|
| **语言与界面** | Kotlin 2.0 · Jetpack Compose (BOM 2024.12) · Material 3 · 自绘 Canvas 图表与料盘 |
| **架构模式** | MVVM + 单向数据流 (`StateFlow`) + 手动依赖注入 (`AppContainer`) |
| **持久化与存储** | Room (Schema v16, KSP, 导出 Schema JSON) · Jetpack DataStore Preferences |
| **性能与一致性** | SQLite 触发器维护 `usage_daily` / `data_revision` · Keyset 有界分页 · 乐观锁 `version` · 追加式 `stock_event` 账本 |
| **本地加密备份** | PBKDF2-HMAC-SHA256 (120,000 轮) + AES-256-GCM (Header AAD) + SAF 文档选择器 |
| **质量保障** | 200+ JVM 单元测试 · 80+ Android 仪器测试（含迁移 / 账本 / 备份 / UI 冒烟） · Android Lint 0 告警 · R8 混淆与资源收缩 |

### 目录结构

```text
app/src/main/java/com/materialmate/app/
├── MainActivity.kt / MaterialMateApplication.kt
├── di/AppContainer.kt              # 手动依赖注入容器
├── data/
│   ├── local/                      # Room 数据库、DAO、实体、v1→v16 迁移与触发器
│   ├── repository/                 # 有界分页与事务仓库（库存、消耗、统计、料盘、字典）
│   ├── backup/                     # 本地口令加密 .mmbak 编解码与跨版本升级导入
│   └── settings/                   # DataStore 主题偏好
├── domain/                         # 领域模型、单号/价格/重量规则、统计引擎与格式化
└── ui/
    ├── MaterialMateApp.kt          # 顶层五标签壳层与全屏二级页导航控制
    ├── theme/                      # Tactile Workshop 色板、等宽数字排版与通用工坊组件
    ├── components/                 # 写实六窗料盘、手绘图表、多色选择器、弹窗
    ├── inbound/                    # 登记入库
    ├── consume/                    # 消耗登记与调整/删除
    ├── inventory/                  # 耗材库存与实体料盘管理
    ├── stats/                      # 数据统计、数值滚轮与图表区滑动过渡、全屏二级详情页
    └── settings/                   # 外观主题、基础字典、备份恢复与关于
```

---

## 🚀 快速开始

### 环境要求

- **JDK 17**（推荐 Eclipse Temurin 17）
- **Android SDK**（`compileSdk 35`、`build-tools 35.0.0`、`minSdk 24`）
- **Gradle 8.9**（仓库自带 Wrapper，无需单独安装）

### 构建与测试

```bash
# 克隆仓库
git clone https://github.com/GuoDaiYi/MaterialMate.git
cd MaterialMate

# macOS / Linux（Windows PowerShell 请将 ./gradlew 替换为 .\gradlew.bat）

# 构建 Debug APK（产物：app/build/outputs/apk/debug/app-debug.apk）
./gradlew assembleDebug

# 运行 JVM 单元测试与 Android Lint 检查
./gradlew testDebugUnitTest lintDebug

# 运行 R8 混淆与资源收缩 Release 构建（可选：通过环境变量注入签名）
./gradlew assembleRelease

# 在已连接的 Android 设备或模拟器上运行仪器测试
./gradlew connectedDebugAndroidTest
```

> **提示**：
> - `gradle/wrapper/gradle-wrapper.properties` 默认使用腾讯云镜像加速国内拉取 Gradle 8.9；海外环境或 GitHub Actions 可将其改为官方源 `https://services.gradle.org/distributions/gradle-8.9-bin.zip`。
> - Release 签名凭证不随仓库保存；如需本地签名构建，请在终端导出环境变量 `MATERIALMATE_RELEASE_STORE_FILE`、`MATERIALMATE_RELEASE_STORE_PASSWORD`、`MATERIALMATE_RELEASE_KEY_ALIAS` 与 `MATERIALMATE_RELEASE_KEY_PASSWORD`。

---

## 📝 最近更新（v5.5）

- **消耗总览动画拆分精修**：切换时间窗口时，上方总用量、折合金额、日均与较前期变化徽标恢复原 **300ms 纵向滚轮**动画并保持位置固定；只有下方图表区（标题 + 用量 / 金额切换 + 柱图 + 点柱提示）做 **300ms 常规横向滑动**。仅切换用量 / 金额口径时上方数值完全静止，只滑动下方图表区；移除柱条 morph，柱图改为轻量静态单帧绘制。
- **颜色库存 kg 数量精简显示**：看板与颜色库存详情均先四舍五入到 `0.01 kg`，再去掉末尾多余的 0——整数不带小数点（`1 kg`）、一位有效小数只显示一位（`1.5 kg` / `0.6 kg`），有两位小数才显示两位（`0.08 kg`，百分位 8 不丢）；其它页面原有格式不变。
- **入库页底部间距打磨**：常规字体下三张卡片继续随可用高度自适应伸展，底部保留 **8dp 呼吸间距**，含备注的表单卡不再贴住「确认入库」结算条，也不再出现此前的大段空白；1.3× 大字体仍完整可读并保留纵向滚动兜底。
- **发布信息**：`versionCode 55 / versionName "5.5"`，Room schema 仍为 v16、无迁移；本版本为 Debug 签名 APK，完整测试与发布记录见 GitHub Releases 与 PRD。

更多历史版本与完整功能规格请参阅 [GitHub Releases](https://github.com/GuoDaiYi/MaterialMate/releases) 与 [产品需求文档（PRD.md）](./PRD.md)。

---

## 📄 开源协议

本项目基于 [MIT License](./LICENSE) 开源。
