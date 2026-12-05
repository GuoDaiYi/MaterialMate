# 材小管 · 打印室耗材管理

**材小管**（MaterialMate）是一款面向学校兴趣社团 3D 打印室的耗材库存管理 Android App。

- 需求文档：[耗材管理系统功能设计.md](./耗材管理系统功能设计.md)（v2.2）
- 当前阶段：需求确认完成，工程待开发（本 README 为首个提交）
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
| 卷数 | 必填整数，范围 1–99，输入小数自动取整 |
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

设计约束：

- 完全离线，不申请网络权限。
- 单账号，无登录体系。
- 金额以「分」为单位存整数，避免浮点误差；重量以「克」为单位存整数，显示时换算为 kg。
- 界面文案统一中文，跟随系统的深色模式。

---

## 4. 数据模型（规划）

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
| 卷数 | 1–99 的整数，小数自动取整 |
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

## 6. 项目结构（规划）

```text
MaterialMate/
├── app/
│   ├── src/main/
│   │   ├── java/com/materialmate/app/
│   │   │   ├── MainActivity.kt
│   │   │   ├── MaterialMateApp.kt
│   │   │   ├── data/
│   │   │   │   ├── local/          # Room 实体、DAO、数据库
│   │   │   │   ├── settings/       # DataStore 外观设置
│   │   │   │   └── repository/     # 库存 / 字典仓库
│   │   │   ├── domain/             # 业务规则（价格推算、编号、校验）
│   │   │   └── ui/
│   │   │       ├── navigation/
│   │   │       ├── inbound/        # 入库页
│   │   │       ├── inventory/      # 库存页
│   │   │       ├── settings/       # 设置页
│   │   │       └── theme/          # 深浅色与配色
│   │   └── res/
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── gradle/
│   └── libs.versions.toml
├── build.gradle.kts
├── settings.gradle.kts
├── gradlew / gradlew.bat
├── .gitignore
├── README.md
└── 耗材管理系统功能设计.md
```

---

## 7. 快速开始

### 7.1 环境要求

- Android Studio（建议 Ladybug 或更新版本，自带 JDK 17）
- Android SDK Platform 35
- 一台 Android 7.0（API 24）及以上的真机，或模拟器

### 7.2 用 Android Studio 运行

1. 打开 Android Studio，选择 **Open**，指向本仓库根目录。
2. 等待 Gradle Sync 完成（首次会下载依赖）。
3. 连接真机或启动模拟器。
4. 点击 **Run ▶**。

### 7.3 命令行构建

```bash
# Windows
gradlew.bat assembleDebug

# macOS / Linux
./gradlew assembleDebug
```

产物路径：`app/build/outputs/apk/debug/app-debug.apk`。

> 说明：工程尚未创建，以上命令在完成项目脚手架后可用。

---

## 8. 连接到 GitHub

本机当前未安装 Git。先完成下面的前置步骤，再选择一种方式推送。

### 8.1 前置：安装并配置 Git

1. 安装 Git for Windows：<https://git-scm.com/download/win>（一路默认即可）。
2. 在 PowerShell 中确认安装成功：

   ```powershell
   git --version
   ```

3. 配置提交身份（只需一次）：

   ```powershell
   git config --global user.name "你的名字"
   git config --global user.email "你的邮箱"
   ```

### 8.2 方式一：命令行推送到已有空仓库

在项目根目录 `D:\MaterialMate` 依次执行（把 `<仓库地址>` 替换成你的仓库 URL，例如 `https://github.com/你的用户名/MaterialMate.git`）：

```powershell
git init
git add .
git commit -m "chore: 初始化项目与 README"
git branch -M main
git remote add origin <仓库地址>
git push -u origin main
```

如果使用 SSH 地址（`git@github.com:...`），需先在 GitHub 添加本机 SSH Key；用 HTTPS 地址则按提示登录即可。

### 8.3 方式二：在 Android Studio 中操作

1. 打开项目后，菜单 **VCS → Enable Version Control Integration → Git**。
2. 右键项目根目录 → **Git → Add**，再 **Commit Directory**，填写提交信息并提交。
3. 菜单 **Git → Manage Remotes → +**，名称填 `origin`，URL 填仓库地址。
4. **Git → Push**，选择 `main` 分支推送。

### 8.4 建议的 `.gitignore`

创建 Android 工程后，把以下内容保存为根目录 `.gitignore`：

```gitignore
*.iml
.gradle/
local.properties
.idea/
.DS_Store
build/
captures/
.externalNativeBuild/
.cxx/
*.apk
*.aab
*.keystore
```

> `local.properties` 包含本机 SDK 路径，不要提交。

---

## 9. 开发计划

- [x] 需求梳理（v2.2）
- [x] 技术选型与数据模型设计
- [x] README
- [ ] 工程脚手架（Gradle + Compose + Room + DataStore）
- [ ] 主题与导航骨架
- [ ] 选项字典与设置页
- [ ] 入库流程（含二次确认、价格推算、编号生成）
- [ ] 库存分组、统计、搜索、修改、删除
- [ ] 深浅色外观切换与持久化
- [ ] 真机/模拟器验证与 APK 构建

---

## 10. 说明

- App 显示名称为「材小管」，仓库与工程代号沿用 `MaterialMate`。
- 需求范围以 [耗材管理系统功能设计.md](./耗材管理系统功能设计.md) 为准。
- 本仓库当前只包含需求文档与 README，代码将按第 9 节计划逐步提交。
