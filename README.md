# 材小管 · 打印室耗材管理

**材小管**（MaterialMate）是一款面向学校兴趣社团 3D 打印室的耗材库存管理 Android App。

- 需求文档：[耗材管理系统功能设计.md](./耗材管理系统功能设计.md)（v2.3）
- 当前阶段：Android 与 Web 预览版均已通过本地验证，等待人工审核后再推送
- 数据策略：单机、单账号，所有数据保存在本机，不依赖服务器

---

## 1. 项目简介

材小管只做两件事：**登记入库** 和 **库存管理**。没有登录、注册、成员管理或角色权限，打开即用。

核心特点：

- 入库时按「品牌 + 种类 + 颜色 + 单卷重量」快速登记，可现场新增选项，不用退出流程。
- 每一卷耗材都是独立记录，能单独修改剩余量、单独删除。
- 库存按「品牌 + 种类 + 颜色」自动分组，配合卷数、剩余合计、估算价值三个统计口径。
- 支持浅色 / 深色 / 跟随系统三种外观，选择在本机保存。

---

## 2. 功能清单

### 2.1 入库

| 能力 | 说明 |
| --- | --- |
| 选项选择 | 品牌、种类、颜色、重量均为按钮 / 调色盘选择，也可现场新增 |
| 颜色 | 调色盘 + 自定义取色器，新增颜色立即出现在调色盘 |
| 卷数 | 必填整数，范围 1–99；输入小数会立即提示错误并阻止入库 |
| 价格 | 单卷价格与总价二选一，填写一个自动推算另一个，保留两位小数 |
| 总重量 | 自动计算「单卷重量 × 卷数」 |
| 二次确认 | 入库前弹窗复核全部字段，可返回修改并保留表单 |
| 生成记录 | 每卷生成一条独立库存记录，入库单号形如 `RK-20261201-001-01` |
| 表单重置 | 入库成功后表单立即清空，不保留上次的值 |

### 2.2 库存

| 能力 | 说明 |
| --- | --- |
| 分组展示 | 按「品牌 + 种类 + 颜色」分组，组内逐卷展示 |
| 单卷信息 | 入库单号、单卷重量、剩余、单价、入库日期、备注 |
| 剩余可视化 | 数值 + 小进度条 + 百分比 |
| 顶部统计 | 在库卷数、剩余合计（kg）、估算价值、选项字典条目数 |
| 搜索 | 按品牌、种类、颜色、入库单号、备注过滤 |
| 修改 | 调整剩余重量（kg，精度 0.001）与备注 |
| 删除 | 二次确认后删除，不可恢复 |

### 2.3 选项字典与设置

- 四类字典：品牌、种类、颜色、重量，均可现场新增并长期保存。
- 设置页统一管理品牌 / 种类 / 颜色标签：新增、改名、删除。
- 改名后已有库存中的对应标签**同步更新**。
- 删除标签前提示受影响的库存数量，删除后旧库存仍保留标签名称。

预设值：

| 字典 | 预设值 | 规则 |
| --- | --- | --- |
| 品牌 | 拓竹、三绿、GEEK、大简、爱乐酷 | 重名（忽略大小写）阻止 |
| 种类 | PLA、PETG、ABS、TPU | 重名阻止；自动去掉「线材」后缀 |
| 颜色 | 白、黑、透明、金、银、蓝、灰、红、绿、橙、黄、紫、粉、青、棕（15 色） | 名称 + 色值；重名阻止 |
| 重量 | 1kg、0.5kg、2kg（按此顺序） | 按 kg 填写，最小精度 0.001kg |

### 2.4 外观

- 默认跟随系统深浅色。
- 右上角循环切换：跟随系统 → 浅色 → 深色 → 跟随系统。
- 选择保存在本机；「跟随系统」时随系统外观实时变化。

---

## 3. 技术方案

| 项 | 选型 |
| --- | --- |
| App 名称 | 材小管（MaterialMate） |
| 语言 | Kotlin |
| UI | Jetpack Compose + Material 3 |
| 架构 | 单 Activity + MVVM（ViewModel / Repository） |
| 导航 | Navigation Compose |
| 本地存储 | Room（库存、字典）+ DataStore Preferences（外观设置） |
| 构建 | Gradle Kotlin DSL + Version Catalog（`libs.versions.toml`） |
| 异步 | Kotlin Coroutines + Flow |
| 最低版本 | minSdk 24，targetSdk 35 |
| JDK | 17 |
| 包名 | `com.materialmate.app` |
| 电脑端预览 | 原生 HTML / CSS / JavaScript + `localStorage`（位于 `web/`） |

设计约束：

- 完全离线，不申请网络权限。
- 单账号，无登录体系。
- 移动端采用底部导航（对应需求文档中的左侧导航），共「入库 / 库存 / 设置」三个入口。
- 金额以「分」为单位存整数，避免浮点误差；重量以「克」为单位存整数，显示时换算为 kg。
- 界面文案统一中文，跟随系统的深色模式。

---

## 4. 数据模型

### 4.1 库存条目 `inventory_item`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | String (UUID) | 主键 |
| ticketNo | String | 入库单号 `RK-yyyyMMdd-序号-卷序号` |
| brandName | String | 品牌名称（快照） |
| typeName | String | 种类名称（快照） |
| colorName | String | 颜色名称（快照） |
| colorHex | String | 颜色色值 |
| unitWeightGrams | Int | 单卷重量（克） |
| remainingGrams | Int | 剩余重量（克） |
| unitPriceCents | Int | 单卷价格（分） |
| inboundDate | String | 入库日期 `yyyy-MM-dd` |
| note | String | 备注 |
| createdAt | Long | 创建时间戳 |

### 4.2 字典

| 表 | 字段 |
| --- | --- |
| `brand` | id、name、sortOrder |
| `material_type` | id、name、sortOrder |
| `color_label` | id、name、hex、sortOrder |
| `weight_preset` | id、grams、sortOrder |

### 4.3 设置

| 键 | 值 |
| --- | --- |
| `theme_mode` | `SYSTEM` / `LIGHT` / `DARK` |
| `ticket_seq` | 当日入库序号计数 |

---

## 5. 关键业务规则

| 场景 | 规则 |
| --- | --- |
| 必填校验 | 品牌、种类、颜色、重量未选或卷数未填时给出提示 |
| 卷数校验 | 必须为 1–99 的整数；输入小数提示「卷数必须为整数」并阻止入库，不再静默取整 |
| 价格二选一 | 以最后填写的一项为准，另一项自动覆盖；都不填按 0 入库 |
| 重量精度 | 0.001kg（1 克），入库与修改剩余均按此精度 |
| 重名 | 忽略大小写判重，命中即阻止新增 |
| 种类后缀 | 输入「PLA 线材」自动存为「PLA」 |
| 估算价值 | Σ 单卷价格 ×（剩余 ÷ 单卷重量） |
| 标签改名 | 同步更新库存中的同名标签 |
| 删除标签 | 先提示引用数量；删除后旧库存保留名称，不丢数据 |
| 删除库存 | 二次确认，不可恢复 |
| 数据存储 | 仅本机；清除应用数据会一并丢失 |

---

## 6. 项目结构

```text
MaterialMate/
├── app/
│   ├── src/main/
│   │   ├── java/com/materialmate/app/
│   │   │   ├── MainActivity.kt
│   │   │   ├── MaterialMateApplication.kt
│   │   │   ├── data/
│   │   │   │   ├── local/          # Room 实体、DAO、数据库、种子数据
│   │   │   │   ├── settings/       # DataStore 外观设置
│   │   │   │   └── repository/     # 库存 / 字典仓库
│   │   │   ├── di/AppContainer.kt
│   │   │   ├── domain/             # 价格、编号、格式化与校验
│   │   │   └── ui/
│   │   │       ├── MaterialMateApp.kt
│   │   │       ├── components/     # 色块、弹窗、取色器
│   │   │       ├── inbound/        # 入库页
│   │   │       ├── inventory/      # 库存页
│   │   │       ├── settings/       # 设置页
│   │   │       └── theme/          # 深浅色与配色
│   │   └── res/
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── web/                        # 电脑端 Web 预览版（静态页面 + 本地服务器）
│   ├── index.html
│   ├── styles.css
│   ├── app.js
│   └── serve.js
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/
├── build.gradle.kts
├── settings.gradle.kts
├── gradlew / gradlew.bat
├── .gitignore
├── README.md
└── 耗材管理系统功能设计.md
```

---

## 7. 快速开始

### 7.1 电脑端直接测试（Web 预览版）

`web/` 目录是功能一致的浏览器版，适合在电脑上快速验收，不需要 Android 环境。

**方式一（最简单）**：直接双击 `web/index.html`，用 Chrome / Edge 打开。

**方式二（推荐）**：在仓库根目录运行：

```powershell
node web/serve.js
```

然后访问 <http://localhost:5173>，按 `Ctrl+C` 停止。

说明：

- 数据保存在浏览器的 `localStorage`，与 Android App 的数据互不相通。
- 左侧（窄屏为顶部）导航切换「入库 / 库存 / 设置」；侧边栏底部或顶部右侧按钮循环切换外观。
- 卷数输入 `5.4` 会立即提示「卷数必须为整数」，且无法确认入库。
- 清空测试数据：浏览器开发者工具 → Application → Local Storage → 删除 `materialmate.*` 项；或使用无痕窗口测试。

### 7.2 环境要求

- Android Studio（建议 Ladybug 或更新版本，自带 JDK 17）
- Android SDK Platform 35
- 一台 Android 7.0（API 24）及以上的真机，或模拟器

### 7.3 用 Android Studio 运行

1. 打开 Android Studio，选择 **Open**，指向本仓库根目录。
2. 等待 Gradle Sync 完成（首次会下载依赖）。
3. 连接真机或启动模拟器。
4. 点击 **Run ▶**。

### 7.4 命令行构建

```bash
# Windows
gradlew.bat assembleDebug

# macOS / Linux
./gradlew assembleDebug
```

产物路径：`app/build/outputs/apk/debug/app-debug.apk`。

> 本机已使用 JDK 17 + Android SDK 35 完成 `assembleDebug` 构建；首次构建会自动下载 Gradle 与依赖，`local.properties` 已被 `.gitignore` 忽略。

---

## 8. 连接到 GitHub

仓库已连接：<https://github.com/GuoDaiYi/MaterialMate>。后续代码请先人工审核，审核通过后再推送。

### 8.1 Git 环境

本机已安装 Git 2.56.1，仓库已配置 `origin` 与提交身份。如需在新电脑上继续开发：

1. 安装 Git for Windows：<https://git-scm.com/download/win>。
2. 配置提交身份：

   ```powershell
   git config --global user.name "你的名字"
   git config --global user.email "你的邮箱"
   ```

### 8.2 命令行提交与推送

当前代码已完成但尚未提交/推送，等待人工审核。审核通过后执行：

```powershell
git add .
git commit -m "feat: 完成材小管 Android 首版"
git push
```

首次推送使用 HTTPS 时会弹出 GitHub 浏览器登录授权。

如果使用 SSH 地址（`git@github.com:...`），需先在 GitHub 添加本机 SSH Key；用 HTTPS 地址则按提示登录即可。

### 8.3 方式二：在 Android Studio 中操作

1. 打开项目后，菜单 **VCS → Enable Version Control Integration → Git**。
2. 右键项目根目录 → **Git → Add**，再 **Commit Directory**，填写提交信息并提交。
3. 菜单 **Git → Manage Remotes → +**，名称填 `origin`，URL 填仓库地址。
4. **Git → Push**，选择 `main` 分支推送。

### 8.4 `.gitignore`

根目录 `.gitignore` 已包含构建产物、签名文件、本地配置、token、虚拟环境等排除规则，例如：

```gitignore
.gradle/
local.properties
.idea/
build/
*.apk
*.aab
*.jks
*.keystore
keystore.properties
secrets.properties
*.token
.env
.env.*
.venv/
venv/
```

> `local.properties` 包含本机 SDK 路径，不要提交。

---

## 9. 隐私与数据安全

- App **不申请网络权限**，所有数据仅保存在本机 Room 数据库与 DataStore。
- Web 预览版为纯静态页面，数据只写入浏览器 `localStorage`；`serve.js` 仅在本机 `localhost` 提供静态文件，不访问外部网络。
- 不接入统计、广告或任何第三方 SDK，不收集设备信息。
- `android:allowBackup="false"`，避免库存数据进入系统云备份。
- `.gitignore` 已排除签名文件（`*.jks` / `*.keystore`）、`local.properties`、`.env`、token、虚拟环境与构建产物。
- 请勿把个人 Token、签名密码写入源码或提交到 Git；签名配置建议放在本地 `keystore.properties` 并保持忽略。

---

## 10. 开发计划

- [x] 需求梳理（v2.3）
- [x] 技术选型与数据模型设计
- [x] README
- [x] 工程脚手架（Gradle + Compose + Room + DataStore）
- [x] 主题与导航骨架
- [x] 选项字典与设置页
- [x] 入库流程（含二次确认、价格推算、编号生成）
- [x] 库存分组、统计、搜索、修改、删除
- [x] 深浅色外观切换与持久化
- [x] 修复卷数输入小数被静默取整的问题（现提示错误并阻止入库）
- [x] 电脑端 Web 预览版（`web/`）
- [x] Debug APK 构建通过
- [ ] 真机 / 模拟器功能验证

### 审核建议

电脑端可直接用 `web/` 走完以下流程；Android APK 操作路径相同。

1. **入库**：现场新增一个品牌、颜色和重量；填 2 卷并只填单卷价格，确认总价与二次确认弹窗；提交后检查表单清空与单号 `RK-日期-序号-卷号`。
2. **库存**：按品牌 / 单号搜索；修改某卷剩余重量与备注；删除一卷并确认提示。
3. **设置**：重命名品牌后回库存页确认已同步；删除一个被使用的颜色，确认历史库存仍保留名称。
4. **外观**：连续点击右上角按钮切换三种模式，重启 App 后确认选择保留。

---

## 11. 说明

- App 显示名称为「材小管」，仓库与工程代号沿用 `MaterialMate`。
- 需求范围以 [耗材管理系统功能设计.md](./耗材管理系统功能设计.md) 为准。
- 本仓库包含需求文档、README 与完整 Android 工程源码。
