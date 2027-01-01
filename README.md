<div align="center">

# 材小管 · MaterialMate

**面向 3D 打印工作室与校园创客社团的「离线 App + 蓝牙智能耗材称」软硬件一体化耗材重量管理系统**

极简、离线优先、软硬件联动开箱即用 —— 覆盖「入库称毛重锁定皮重」「消耗放秤直读同步」「库存与料盘管理」「数据统计」全链路，同时完整保留纯手工记账体验。

[![Latest Release](https://img.shields.io/github/v/release/GuoDaiYi/MaterialMate?color=00676B&label=Release)](https://github.com/GuoDaiYi/MaterialMate/releases/latest)
[![Min SDK](https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![License: MIT](https://img.shields.io/badge/License-MIT-8C4E22.svg)](./LICENSE)

[下载最新安装包 (Releases)](https://github.com/GuoDaiYi/MaterialMate/releases/latest) · [产品需求文档 (PRD)](./PRD.md) · [反馈问题 (Issues)](https://github.com/GuoDaiYi/MaterialMate/issues)

</div>

---

## ✨ 项目亮点

- **⚖️ 蓝牙智能耗材称软硬件联动（全链路重量管理）**：App 已深度接入自制低功耗蓝牙（BLE）智能耗材称，形成「**入库称整盘毛重（耗材+料盘）→ 自动推算并锁定本卷空盘皮重 → 消耗时放盘上秤直读毛重、自动带入入库毛重与锁定皮重一键扣重**」的完整重量管理闭环；支持远程去皮、两步校准、一键撤回、多料盘种类皮重记忆及无硬件「模拟称体验模式」，同时 100% 保留原有纯手动入库与消耗登记流程。
- **🔒 核心业务 100% 离线与隐私优先**：无账号、无云端上传，库存、统计与备份数据全部保存在本机应用沙箱；支持口令加密 `.mmbak`（AES-256-GCM + PBKDF2-HMAC-SHA256）离线导出与跨设备恢复。可选的**应用自动更新**默认关闭，开启后仅访问项目公开的 GitHub Releases 检查并下载安装包，不依赖自建服务器，也不会上传任何库存数据。
- **🎨 清植手账（Leaf & Paper）× Material 3 视觉体系**：清新叶绿主色（浅色 `#287D4C` / 深色 `#7CD69E`）配合零阴影纸感层次、Editorial 顶栏、`FloatingLeafDock` 悬浮胶囊底栏与开放式账本排版，全面启用 `tnum` 等宽数字对齐；完整支持**浅色 / 深色 / 跟随系统**、Android 12+ 可选 **Material You 动态配色**、边到边系统栏、大屏自适应与预测性返回手势预览。
- **✨ Google One 风格 6 页动态新手引导**：纯 Compose `Canvas` + `graphicsLayer` 打造（零 Lottie/视频依赖）：流动极光背景、双轨星环与旋转完整 App 图标、扇形入库卡与扫光单号、精确同心水波的料盘三态轨道、实时称重仪表盘联动舞台、实时挤出波浪丝的 3D 喷嘴及极光面积折线与加密盾；首次启动自动展示，也可在设置页随时重新打开。
- **🧵 写实六窗计量料盘 & 多色丝绸支持**：手绘 Canvas 六窗同心筋条料盘，实时按角度渲染剩余比例；支持双色 / 三色 Silk 丝绸耗材与自定义 HEX 取色。
- **📊 丝滑原生数据与全应用统一动效**：基于 `Motion.kt`（M3 Expressive 曲线 + GPU 合成优先）重做全应用动效体系。消耗总览支持 7 天 / 30 天 / 3 个月 / 6 个月 / 1 年与用量 / 金额切换：**时间窗口切换时下方图表区短程视差切换，上方总用量、折合金额、日均与较前变化徽标纵向滚轮过渡；同一窗口内切换用量 / 金额时柱形图原地平滑 morph 高度与平均线、不横向滑动**；主标签采用 Material 3 Fade-Through 无叠影切换，支持「重置引导」错峰进出场动画。
- **🌐 中英双语即时切换**：支持**跟随系统 / 中文 / English** 三档语言切换（DataStore 持久化，无需重启 Activity），针对英文界面长度完成宽度、换行与单复数适配。
- **🛡️ 严谨的数据完整性**：Room Schema v16 完整无损迁移链（`v1 → v16`）、SQLite 触发器自动维护日汇总与修订号、不可篡改的追加式 `stock_event` 库存事件账本、SQL 下推检索与有界 Keyset 分页。
- **🤖 可选应用内 AI 仓库助手（BYOK）**：支持用户自带 API Key（Android Keystore AES-256-GCM 加密本地保存，绝不上传或写入 `.mmbak` 备份），兼容 DeepSeek / OpenAI / 通义千问 / Gemini / 硅基流动 / 智谱及任意 HTTPS OpenAI 兼容接口并支持实时拉取 `/models`；可查阅库存/消耗/价格给出总结与备货建议，执行入库/消耗/修改/删除等写操作前**必须人工确认**，支持多轮批量确认与多对话独立会话。

---

## 📱 核心功能

| 模块 | 核心能力 |
|---|---|
| **登记入库（含称重毛重）** | 一屏高密度账本表单：顶部实时料盘铭牌预览卡、品牌 / 种类 / 子项 / 颜色（支持 Silk 1–3 色与自定义取色）、单卷重量快捷胶囊（含 `0.05–20 kg` 自定义）、**可选「入库毛重（含料盘）」直连蓝牙称一键采纳或手动输入（自动推算并锁定本卷空盘皮重）**、卷数步进器（1–99）、单价 / 总价双向自动互算、批量料盘分配，自动生成规范单号（如 `261218-BAM-RDGD-PLA-Silk-01`）。留空毛重即可走原有纯手工入库。 |
| **蓝牙称重 & 消耗登记** | 顶部松绿渐变「今日消耗」Hero 看板 + **「蓝牙智能称重」快捷入口**：放盘上秤 3 秒直读实时毛重，自动按「本卷入库锁定皮重 > 料盘种类记忆皮重 > 默认皮重」扣除空盘重量并展示较入库毛重差值，一键同步消耗或校准并支持撤回（内置无硬件 Demo 模式）；同时完整保留手动「+ 添加消耗」快速筛选、快捷克数 / 用尽 / 精确输入、未拆封绑盘指引与历史记录按日分组调整/删除。 |
| **库存 & 料盘** | 「耗材 / 料盘」顶部滑动切换；紧凑 4 指标概览条 + 胶囊搜索 + 状态筛选；按规格分组折叠吸顶展示写实料盘与剩余克数；单卷支持五态流转（未拆封 / 已使用 / 已用尽 / 已废弃 / 散盘）、编辑信息、绑定与退绑实体料盘、整组管理。 |
| **数据统计** | 三张核心看板：① **颜色库存**（一行 5 色精致细竖条网格 `6 dp × 38 dp`，千克数量最多保留两位小数并去掉末尾 0，点按进入全屏颜色库存详情）；② **消耗总览**（5 档时间窗口 + 上方数值组原纵向滚轮 / 时间窗口切换时下方图表区常规横向滑动、用量 / 金额口径切换时柱形图原地直接变高度 + 日均与较前期对比 + 点柱查看明细抽屉）；③ **价格走势**（等宽吸附卡片 + 按天/月自适应折线 + 全屏采购记录详情页）。 |
| **设置、备份与更新** | 顶部「外观主题」三段切换与 Android 12+ 可选「动态配色」（Material You 壁纸取色）；可选「自动更新」（默认关闭）支持「仅 Wi-Fi 自动下载」（默认开启，蜂窝网络弹窗提醒、手动确认后下载）；「AI 助手配置」（自带 API Key、预设与 `/models` 拉取、测试连接）；「新手引导」随时重看入口；五大字典（品牌 / 种类 / 子项 / 颜色 / 料盘种类）统一分组折叠维护；本机口令加密 `.mmbak` 备份导出与事务原子恢复（兼容历史 schema v13–v16 备份升级导入）。 |
| **AI 仓库助手** | 全局顶栏右上角一键进入全屏对话，默认打开即全新空白会话，支持「历史对话」管理与切换；内置 7 个只读分析工具（库存/消耗/续航/价格/料盘/字典）和 9 个需人工确认的写操作工具（入库/消耗/删记录/改状态/校准余量/删料卷/增删料盘/管理字典），同轮多操作提供「全部确认执行 / 全部取消」批量确认栏。 |

---

## 🏗️ 架构与技术栈

| 层次 | 技术与实现 |
|---|---|
| **语言与界面** | Kotlin 2.0 · Jetpack Compose (BOM 2024.12) · Material 3 · 自绘 Canvas 图表与料盘 |
| **架构模式** | MVVM + 单向数据流 (`StateFlow`) + 手动依赖注入 (`AppContainer`) |
| **持久化与存储** | Room (Schema v16, KSP, 导出 Schema JSON) · Jetpack DataStore Preferences（应用偏好 `materialmate_settings` 与蓝牙秤单卷毛重/皮重记忆 `materialmate_scale`） |
| **硬件蓝牙联动** | Android 原生 BLE GATT（服务 UUID `6d617465-7269-616c-7363-616c65000001`，零第三方 BLE 库）· 支持实时毛重通知、远程去皮（`TARE`）、已知重物校准（`CAL:<g>`）与无硬件 Demo 模式 |
| **应用更新** | 公开 GitHub Releases API（匿名、无自建服务器）· `HttpURLConnection` HTTPS 流式下载与进度回报 · GitHub SHA-256 + APK 包名 / 版本 / 签名证书 / versionCode 校验 · FileProvider + 系统 Package Installer（用户确认，不静默安装） |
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
│   ├── settings/                   # DataStore 主题、语言与自动更新偏好
│   ├── scale/                      # BLE 智能耗材称 GATT 客户端（含 Demo 模式）与单卷入库毛重 / 锁定皮重持久化
│   ├── update/                     # GitHub Releases 检查、HTTPS 下载、APK 校验与更新协调
│   └── ai/                         # OpenAI 兼容 HTTPS 客户端、Keystore 密钥存储、多对话存储、Agent 工具箱
├── domain/                         # 领域模型、单号/价格/重量规则、BLE 称重与毛重皮重推算、统计引擎与格式化
└── ui/
    ├── MaterialMateApp.kt          # 顶层五标签壳层、全屏蓝牙称重页与二级页导航控制
    ├── theme/                      # 清植手账色板、统一动效令牌 Motion、双语 AppStrings 与通用组件
    ├── components/                 # 写实六窗料盘、手绘图表、多色选择器、弹窗
    ├── inbound/                    # 登记入库（含直连称重采纳入库整盘毛重）
    ├── consume/                    # 消耗登记（含蓝牙智能称重快捷入口与手动记录/调整/删除）
    ├── scale/                      # 蓝牙智能称重实时仪表盘、入库锁定皮重回显、差值核对与远程校准
    ├── inventory/                  # 耗材库存与实体料盘管理
    ├── stats/                      # 数据统计、数值滚轮与图表区滑动过渡、全屏二级详情页
    ├── onboarding/                 # Google One 风格 6 页动态新手引导（含蓝牙智能称重舞台）
    ├── settings/                   # 外观主题、自动更新卡片、AI 配置卡片、基础字典、备份恢复与关于
    ├── update/                     # 全局版本发现 / 下载完成 / 安装提示对话框
    └── ai/                         # 全屏 AI 对话页、批量确认卡片、历史对话与配置抽屉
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

## 📝 最近更新

### v6.4（已发布，2027-01-01）：蓝牙智能耗材称全链路重量管理、6 页动态引导与单屏零滚动入库精修

- **⚖️ 从入库到消耗的软硬件全链路重量管理**：
  - **入库称整盘毛重**：入库页新增与「备注」对称的单行「入库毛重 · 含料盘 (g)」输入条，连接蓝牙称后一键「采纳 XXXX g」或手工填重，自动推算并按卷锁定精确空盘皮重（`皮重 = 毛重 − 标称净重`），持久化至独立 DataStore `materialmate_scale`（Room 仍为 v16 无迁移、`.mmbak` 备份完全兼容）；留空毛重即可继续纯手工入库。
  - **消耗放秤直读同步**：新增全屏「蓝牙智能称重」页面（原生 Android BLE GATT，零第三方 BLE 库，服务 UUID `6d617465-7269-616c-7363-616c65000001`），配备 240° 同心环形实时仪表盘、远程去皮、两步校准与无硬件「模拟称体验模式」；选卷时按「本卷入库锁定皮重 > 料盘种类记忆皮重 > 默认皮重」自动扣重，展示较入库毛重差值，一键同步消耗或向上校准并支持撤回，完整保留原有「+ 添加消耗」手动流程。
- **📐 入库单屏零滚动重构与颜色库存细条优化**：顶部「待入库」铭牌卡精炼为双行排版（并排颜色胶囊与锁皮徽标），结合单行毛重/备注条与像素级自适应格距分配，常规屏下所有入库字段（含备注）一屏可见、零滚动完成；「数据统计 → 颜色库存」竖条宽度收窄至 `6 dp`（高度 `38 dp`），视觉更纤细轻盈。
- **✨ 6 页 Google One 风格动态新手引导**：升级新手引导至 6 页，新增蓝牙智能称重实时仪表盘动态舞台页。
- **发布信息**：`versionCode 64 / versionName "6.4"`，无新增第三方依赖，Room schema 仍为 v16、无迁移。

### v6.3（已发布，2026-12-27）：应用内 AI 仓库助手、多对话系统与人工确认写操作

- **用户自带 API Key（本地加密、零硬编码）**：新增 `AiSecretStore`（`AndroidKeyStore` AES-256-GCM，私有文件存储），不写入源码、APK、Room 数据库、`.mmbak` 备份或云备份；强制 HTTPS 与错误信息自动脱敏。
- **Preset 更新与实时拉取 `/models`**：内置 DeepSeek（`deepseek-flash`）、OpenAI（`gpt-6-luna`）、通义千问（`qwen-plus`）、Gemini（`gemini-3.5-flash-lite`）、硅基流动（`Qwen/Qwen3-32B`）、智谱 GLM（`glm-4.7-flash`）与自定义 HTTPS 预设，并支持一键 `GET /models` 动态拉取可用模型列表。
- **只读分析 + 人工确认写操作 Agent**：内置 7 个只读分析工具（库存总览、料卷搜索、消耗统计与续航天数、消耗流水、价格历史、料盘列表、字典配置）与 9 个需人工确认的写操作工具（添加/删除消耗、批量入库、修改状态、校准余量、删除料卷、增删料盘、管理字典），支持单卡确认及批量「全部确认执行 / 全部取消」。
- **多对话独立会话与体验优化**：默认打开即全新空白会话，顶栏提供「历史对话」抽屉与「新建对话」按钮；支持 Markdown 表格卡片渲染、IME 自适应独立 Snackbar、底层无障碍语义隔离及完整中英双语文案。
- **发布信息**：`versionCode 63 / versionName "6.3"`，无新增第三方依赖，Room schema 仍为 v16、无迁移。

### v5.8（已发布，2026-12-24）：对齐 Google Android 官方设计指南

- **边到边与系统栏**：`enableEdgeToEdge` 随浅/深色主题动态同步透明状态栏与导航栏，API 29+ 关闭三按钮导航对比度薄纱层；冷启动窗口背景色与画布一致；主壳层与数据二级页 `TopAppBar` 接入 `pinnedScrollBehavior()` 滚动色调过渡；尊重横向刘海屏安全区与 `adjustResize` + `imePadding()` 键盘避让。
- **自适应布局与预测性返回**：按窗口宽度断点自动切换底部 `NavigationBar`（M3 `surfaceContainer` 容器与 `labelMedium` 标签）与大屏侧边 `NavigationRail`，中/大屏对内容施加最大宽度约束居中显示；Manifest 启用 `enableOnBackInvokedCallback`，数据二级详情页支持 `PredictiveBackHandler` 边缘侧滑实时缩放与圆角预览。
- **主题、动态配色与无障碍**：新增统一 `WorkshopShapes` 令牌；Android 12+ 设置页新增可选 **Material You「动态配色」**（默认关闭，保留松绿品牌色）；全应用底部抽屉统一 `surfaceContainerLow` 层级；补齐全应用 `≥ 48dp` 触控目标、TalkBack 标题/折叠语义、轻微触感反馈与消耗页滚动悬浮 FAB。
- **发布信息**：`versionCode 58 / versionName "5.8"`，无新增第三方依赖，Room schema 仍为 v16、无迁移；已安装 v5.7 的设备可直接通过应用内更新升级；本版本为 Debug 签名 APK，完整测试与发布记录见 GitHub Releases 与 PRD。

### v5.7（已发布，2026-12-22）：应用自动更新

- **可选开关，默认关闭**：设置页新增独立「自动更新」卡片；关闭时不自动联网，仅保留手动「检查更新」。
- **不用自建服务器**：直接使用公开仓库 GitHub Releases 最新稳定版作为更新源；开启后启动即检查，有新版本自动下载，完成后弹窗提示安装；关闭状态下手动检查会先展示更新说明，用户确认后才下载。
- **下载与安装安全**：只接受 HTTPS 更新源与安装包；校验附件大小、GitHub SHA-256（发布提供时）、包名、版本名、签名证书连续性与严格递增的 `versionCode`；通过后才交给系统安装器，用户确认安装，不静默安装。下载失败、校验失败、取消、未知来源授权与重试均有明确状态。
- **界面精简**：更新卡片只保留开关、当前版本、必要状态与按钮，不显示说明性小字；更新弹窗只保留版本、更新说明 / 错误原因、核心确认语与按钮。
- **发布信息**：`versionCode 57 / versionName "5.7"`，无新增第三方依赖，Room schema 仍为 v16、无迁移；应用增加 `INTERNET` 与 `REQUEST_INSTALL_PACKAGES` 权限，仅在更新流程使用；本版本为 Debug 签名 APK，完整测试与发布记录见 GitHub Releases 与 PRD。

### v5.6（已发布，2026-12-21）

- **消耗总览口径切换精修**：同一时间窗口内切换「用量 / 金额」时，下方图表区不再横向滑动，标题单位、柱图与点柱提示原地直接更新，**柱形图直接按新口径变化高度**；时间窗口切换时仍保留上方数值组 300ms 纵向滚轮与下方图表区 300ms 常规横向滑动。
- **数据读取与渲染性能优化**：数据页价格规格 / 颜色库存按修订号缓存，窗口切换只重查 `usage_daily`；消耗页快照并行加载并按抽屉开关按需查询；库存搜索取消过期请求、分组单卷并行、料盘与统计聚合缓存；柱图 / 折线图缓存文本排版、料盘几何与笔刷缓存；入库与整组删除账本事件批量写入；数据库打开跳过重复触发器创建。
- **发布信息**：`versionCode 56 / versionName "5.6"`，Room schema 仍为 v16、无迁移；本版本为 Debug 签名 APK，完整测试与发布记录见 GitHub Releases 与 PRD。

更多历史版本与完整功能规格请参阅 [GitHub Releases](https://github.com/GuoDaiYi/MaterialMate/releases) 与 [产品需求文档（PRD.md）](./PRD.md)。

---

## 📄 开源协议

本项目基于 [MIT License](./LICENSE) 开源。
