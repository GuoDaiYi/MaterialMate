# 材小管 · 打印室耗材管理

**材小管**（MaterialMate）是一款面向学校兴趣社团 3D 打印室的耗材库存管理 Android App。

它只做两件事：**登记入库** 和 **库存管理**。打开即用，无需登录或联网，所有数据保存在本机。

## 主要功能

- **入库**：选择品牌、种类、颜色、重量，填写卷数与价格，二次确认后生成带入库单号的逐卷记录。
- **库存**：按「品牌 + 种类 + 颜色」分组展示，支持搜索、修改剩余量与备注、删除。
- **设置**：维护品牌 / 种类 / 颜色字典，改名会同步到历史库存。
- **外观**：支持跟随系统 / 浅色 / 深色三种模式，选择在本机保存。

## 技术栈

Kotlin · Jetpack Compose · Material 3 · Room · DataStore · MVVM

## 构建

```bash
gradlew.bat assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

详细需求与设计见 [PRD.md](./PRD.md)。
