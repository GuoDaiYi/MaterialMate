package com.materialmate.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.materialmate.app.data.settings.AppLanguage
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.StatsRange
import java.util.Locale

/**
 * 材小管双语文案系统（中文 / English）。
 *
 * 使用 `interface` + 单例 `object` 实现：
 * - 零超大构造器（规避 Dalvik/ART 255 寄存器上限）；
 * - 零 Activity 重建：在设置页切换语言即时无闪烁生效；
 * - 编译期全量校验：中英文字段一一对应。
 */
interface AppStrings {
    val isEnglish: Boolean
    // ── Common ──
    val ok: String
    val cancel: String
    val save: String
    val confirm: String
    val delete: String
    val edit: String
    val back: String
    val close: String
    val retry: String
    val clear: String
    val clearFilters: String
    val all: String
    val add: String
    val done: String
    val skip: String
    val next: String
    val undo: String
    val copy: String
    val copied: String
    val view: String
    val bind: String
    val none: String
    val moreOptions: String
    val loading: String
    val selectPlaceholder: String
    val appName: String
    // ── Destinations ──
    val tabInbound: String
    val eyebrowInbound: String
    val titleInbound: String
    val tabConsume: String
    val eyebrowConsume: String
    val titleConsume: String
    val tabInventory: String
    val eyebrowInventory: String
    val titleInventory: String
    val tabStats: String
    val eyebrowStats: String
    val titleStats: String
    val tabSettings: String
    val eyebrowSettings: String
    val titleSettings: String
    // ── Status & Spool helpers ──
    val detachable: String
    val nonDetachable: String
    val detachableDesc: String
    val nonDetachableDesc: String
    val statusUnopened: String
    val statusInUse: String
    val statusUsedUp: String
    val statusDiscarded: String
    val statusLoose: String
    val spoolAvailable: String
    val spoolBound: String
    val spoolExhausted: String
    // ── Inbound ──
    val pendingInbound: String
    val selectSpec: String
    val noColorSelected: String
    val brand: String
    val color: String
    val type: String
    val subtype: String
    val perRollWeight: String
    val customWeight: String
    val rolls: String
    val spool: String
    val noSpool: String
    fun selectedSpoolsCount(count: Int): String
    val unitPrice: String
    val totalPrice: String
    val notePlaceholder: String
    val noteLabel: String
    fun summaryRollsWeight(rolls: Int, weightKg: String): String
    val confirmInbound: String
    val savingInbound: String
    val returnToEdit: String
    val confirmInboundTitle: String
    val labelBrand: String
    val labelType: String
    val labelSubtype: String
    val labelColor: String
    val labelUnitWeight: String
    val labelRolls: String
    val labelTotalWeight: String
    val labelUnitPrice: String
    val labelAvgUnitPrice: String
    val labelInboundDate: String
    val labelNote: String
    // ── Batch Spool Sheet (Redesigned) ──
    val configureSpoolsTitle: String
    val configureSpoolsSubtitle: String
    fun spoolSummaryLine(none: Int, newCount: Int, existing: Int): String
    val presetAllNone: String
    val presetAllNewOem: String
    val presetAutoIdle: String
    val presetBatchNew: String
    fun rollItemTitle(index: Int): String
    val batchNewTitle: String
    fun editRollSpoolTitle(index: Int): String
    val spoolModeNone: String
    val spoolModeNew: String
    val spoolModeExisting: String
    val spoolNoneHint: String
    fun spoolNewSummary(name: String, detachable: Boolean): String
    val spoolTypeUnavailable: String
    val spoolUnavailable: String
    val applyConfig: String
    val applyRollConfig: String
    val searchSpoolPlaceholder: String
    val loadIdleFailed: String
    fun loadedSpoolSummary(loaded: Int, total: Int): String
    fun selectedPrefix(name: String): String
    val noIdleSpools: String
    val noMatchingIdleSpools: String
    val noIdleSpoolsOnPage: String
    val loadMoreIdleSpools: String
    val loadingMore: String
    val spoolTypeLabel: String
    val addSpoolTypeFirst: String
    val spoolTypeHint: String
    // ── Consume ──
    val todayUsage: String
    val estCost: String
    val noRecordsYet: String
    fun countRecords(count: Int): String
    val allRecords: String
    fun totalRecordsCount(total: Int): String
    val loadingRecords: String
    val emptyConsumeTitle: String
    val emptyConsumeDesc: String
    val addConsume: String
    val today: String
    val yesterday: String
    fun remainingShort(grams: Int): String
    val adjustAmount: String
    val deleteRecord: String
    val uneditable: String
    fun loadMoreConsumes(shown: Int, total: Int): String
    fun allConsumesShown(total: Int): String
    val loadingOlderConsumes: String
    val deleteConsumeTitle: String
    val deleteConsumeIrreversible: String
    val deleting: String
    val quickSelect: String
    val quickSelectSubtitle: String
    val quickSelectHint: String
    val clearPick: String
    val filtering: String
    val queryingRolls: String
    val noMatchingRolls: String
    val noConsumableRollsTitle: String
    val noConsumableRollsDesc: String
    val changeMaterial: String
    fun remainingGramsTitle(grams: Int): String
    val afterConsume: String
    val usedUpPreset: String
    val consumeInputLabel: String
    fun confirmConsume(grams: Int?): String
    val savingConsume: String
    val adjustConsumeTitle: String
    val adjustAfterRemaining: String
    val adjustUnchanged: String
    fun adjustRange(min: Int, max: Int): String
    val adjustInputLabel: String
    fun confirmAdjust(grams: Int?): String
    val adjustHint: String
    val spoolRequiredTitle: String
    val spoolRequiredDesc: String
    val bindAndSave: String
    val bindingSpool: String
    val existingIdle: String
    val registerNew: String
    // ── Inventory & Spools ──
    val subTabMaterials: String
    val subTabSpools: String
    val remainingTotal: String
    fun rollsAndTypes(rolls: Int, types: Int): String
    val estValue: String
    val searchInventoryPlaceholder: String
    val statusFilter: String
    fun groupsAndRolls(groups: Int, rolls: Int): String
    fun shownGroups(shown: Int): String
    val emptyInventoryTitle: String
    val emptyInventoryDesc: String
    val noMatchInventoryTitle: String
    val noMatchInventoryDesc: String
    val deleteGroup: String
    fun discardReasonPrefix(reason: String): String
    val bindSpoolLabel: String
    val unregisteredSpool: String
    fun loadMoreGroups(shown: Int, total: Int): String
    fun loadMoreRolls(shown: Int, total: Int): String
    val restoreLoose: String
    val editInfo: String
    val changeStatus: String
    fun currentRemainingPct(pct: Int): String
    fun totalRollWeight(grams: Int): String
    val fullTicketNo: String
    val confirmBind: String
    val bindSpoolTitle: String
    val searchSpoolInvPlaceholder: String
    val spoolIdle: String
    val spoolBoundShort: String
    val spoolUsedUp: String
    val newSpoolBtn: String
    val noSpoolsTitle: String
    val noSpoolsDesc: String
    val noMatchSpoolsTitle: String
    val noMatchSpoolsDesc: String
    val readyToBind: String
    val nonDetachableUsedUpHint: String
    val addSpoolTitle: String
    val registerCount: String
    fun registerSpoolBtn(count: Int): String
    fun spoolMatchSummary(total: Int, shown: Int): String
    fun loadMoreSpools(shown: Int, total: Int): String
    val boundDetails: String
    val spoolProps: String
    val detachOption: String
    val nonDetachOption: String
    val bindMaterial: String
    val releaseSpool: String
    val reactivateSpool: String
    val deleteThisSpool: String
    val releaseTargetLabel: String
    val releaseReasonLabel: String
    val reactivateReasonLabel: String
    val previewEffectLabel: String
    val confirmRelease: String
    val confirmReactivate: String
    fun reverseBindTitle(number: String): String
    val noBindableItems: String
    val noMatchBindable: String
    // ── Stats ──
    val colorStock: String
    val noStock: String
    fun colorCount(count: Int): String
    val emptyColorStock: String
    val colorStockFootnote: String
    fun rollShort(rolls: Int): String
    val consumptionOverview: String
    val usageAndCost: String
    fun avgDaily(grams: Long, cost: String): String
    val noPrevUsage: String
    fun vsPrev(range: String): String
    val metricUsage: String
    val metricCost: String
    val chartAvgLabel: String
    val noUsageData: String
    val tapBarDaily: String
    val tapBarMonthly: String
    val priceTrends: String
    val priceUnit: String
    val noPriceRecords: String
    fun avgPrice(price: String, rolls: Int): String
    val purchaseRecords: String
    fun purchaseCount(count: Int): String
    val firstPurchase: String
    val flatPrice: String
    val backToStats: String
    val priceDetailTitle: String
    val colorDetailTitle: String
    val bucketDetailTitle: String
    fun rangeLabel(range: StatsRange): String
    fun chartTitle(range: StatsRange, daily: Boolean, isCost: Boolean, useKg: Boolean): String
    // ── Settings ──
    val appearance: String
    val themeSystem: String
    val themeLight: String
    val themeDark: String
    val dynamicColor: String
    val dynamicColorOn: String
    val dynamicColorOff: String
    val language: String
    val langSystem: String
    val langZh: String
    val langEn: String
    val autoUpdate: String
    fun currentVersion(version: String): String
    val wifiOnlyAuto: String
    val wifiOnlyOn: String
    val wifiOnlyOff: String
    val checkUpdates: String
    val checkingUpdates: String
    fun upToDate(version: String): String
    val downloadNew: String
    val downloadCellular: String
    val cancelDownload: String
    val installNow: String
    val retryDownload: String
    val retryCheck: String
    val dictionariesTitle: String
    val dictionariesSubtitle: String
    val dictBrands: String
    val dictTypes: String
    val dictSubtypes: String
    val dictColors: String
    val dictSpoolTypes: String
    fun dictCount(count: Int): String
    val backupTitle: String
    val backupDesc: String
    val exportBackup: String
    val importBackup: String
    val backupBusy: String
    fun backupHint(minLen: Int): String
    val guideTitle: String
    val guideSubtitle: String
    val aboutTitle: String
    fun aboutSubtitle(version: String): String
    // ── Onboarding ──
    val guideStartApp: String
    val guideS1Eyebrow: String
    val guideS1Title: String
    val guideS1Body: String
    val guideS1Chips: List<String>
    val guideS2Eyebrow: String
    val guideS2Title: String
    val guideS2Body: String
    val guideS2SampleTitle: String
    val guideS2SampleSub: String
    val guideS2ChipWeight: String
    val guideS2ChipPrice: String
    val guideS2FanLeft: String
    val guideS2FanRight: String
    val guideS3Eyebrow: String
    val guideS3Title: String
    val guideS3Body: String
    val guideS3OrbIdle: Pair<String, String>
    val guideS3OrbBound: Pair<String, String>
    val guideS3OrbUsedUp: Pair<String, String>
    val guideS3Hints: List<String>
    val guideS4Eyebrow: String
    val guideS4Title: String
    val guideS4Body: String
    val guideS4UndoTitle: String
    val guideS4UndoSub: String
    val guideS5Eyebrow: String
    val guideS5Title: String
    val guideS5Body: String
    val guideS5ChipBackup: String
    val guideS5ChipWall: String
    // ── Onboarding New Feature Stages (Scale + AI) ──
    val guideScaleEyebrow: String
    val guideScaleTitle: String
    val guideScaleBody: String
    val guideScaleChipBle: String
    val guideScaleChipManual: String
    val guideScaleReadoutGross: String
    val guideScaleReadoutTare: String
    val guideScaleReadoutSync: String
    val guideAiEyebrow: String
    val guideAiTitle: String
    val guideAiBody: String
    val guideAiChipKeystore: String
    val guideAiPromptSample: String
    val guideAiConfirmTitle: String
    val guideAiConfirmSub: String
    // ── Smart Scale Sync ──
    val scaleTitle: String
    val scaleSubtitleDisconnected: String
    val scaleSubtitleScanning: String
    val scaleSubtitleConnecting: String
    val scaleSubtitleConnected: String
    val scaleSubtitleDemo: String
    val scaleEntryTitle: String
    val scaleEntryDisconnected: String
    val scaleEntryDemo: String
    val scaleEntryOpen: String
    val scaleSettingsTitle: String
    val scaleSettingsDesc: String
    val scaleSettingsLastPrefix: String
    val scaleStatusStable: String
    val scaleStatusSettling: String
    val scaleStatusOffline: String
    val scaleGrossLabel: String
    val scaleTareLabel: String
    val scaleNetLabel: String
    val scaleBtnTare: String
    val scaleBtnCalibrate: String
    val scaleBtnScan: String
    val scaleBtnStopScan: String
    val scaleBtnDisconnect: String
    val scaleBtnDemo: String
    val scaleBtnExitDemo: String
    val scaleBtnReconnect: String
    val scaleShowAllBle: String
    val scaleDevicesHeader: String
    val scaleNoDevicesYet: String
    val scaleDemoPanelTitle: String
    val scaleDemoPanelHint: String
    val scalePickRollTitle: String
    val scalePickRollEmpty: String
    val scalePickRollHint: String
    val scaleChangeRoll: String
    val scaleTareCardTitle: String
    val scaleTareUseCurrent: String
    val scaleTarePresetZero: String
    val scaleTareInputLabel: String
    val scaleRememberedForSpool: String
    val scaleRememberedFromInbound: String
    fun scaleInboundGrossBadge(grossGrams: Int, tareGrams: Int): String
    fun scaleGrossDiffLine(currentGross: Int, initialGross: Int): String
    val inboundGrossLabel: String
    val inboundGrossPlaceholder: String
    val inboundGrossInlinePlaceholder: String
    fun inboundTareShortChip(tareGrams: Int): String
    fun inboundGrossMinChip(minGrams: Int): String
    fun inboundGrossDerivedHint(tareGrams: Int): String
    fun inboundGrossTooLowHint(minGrams: Int): String
    fun inboundScaleUseLive(grossGrams: Int): String
    val inboundScaleConnect: String
    val labelInboundGross: String
    val scaleBookLabel: String
    val scaleMeasuredNetLabel: String
    val scaleClampedWarning: String
    val scaleModeNoChange: String
    fun scaleSyncConsumeCta(grams: Int): String
    fun scaleSyncEmptyCta(grams: Int): String
    fun scaleSyncCalibrateCta(netGrams: Int): String
    val scaleSyncNeedRoll: String
    val scaleSyncNeedDevice: String
    val scaleSessionHistoryTitle: String
    val scaleCalibrateTitle: String
    val scaleCalibrateStep1: String
    val scaleCalibrateStep2: String
    val scaleCalibrateWeightLabel: String
    val scaleCalibrateSave: String
    val scaleCalibrateReset: String
    val scaleGuideTitle: String
    val scaleGuideBody: String
    // ── AI Assistant ──
    val aiButtonLabel: String
    val aiTitle: String
    val aiSubtitleUnconfigured: String
    val aiUnconfiguredTitle: String
    val aiUnconfiguredBody: String
    val aiConfigureNow: String
    val aiWelcomeTitle: String
    val aiWelcomeBody: String
    val aiPromptSummaryTitle: String
    val aiPromptSummaryText: String
    val aiPromptRestockTitle: String
    val aiPromptRestockText: String
    val aiPromptConsumeTitle: String
    val aiPromptConsumeText: String
    val aiPromptInboundTitle: String
    val aiPromptInboundText: String
    val aiInputPlaceholder: String
    val aiSend: String
    val aiStop: String
    val aiClearChatTitle: String
    val aiClearChatBody: String
    val aiConfirmAction: String
    val aiCancelAction: String
    val aiRiskNormal: String
    val aiRiskDestructive: String
    val aiActionExecuted: String
    val aiActionCancelled: String
    val aiActionFailed: String
    val aiActionExecuting: String
    fun aiBatchPendingHeader(count: Int): String
    val aiConfirmAll: String
    val aiCancelAll: String
    val aiBatchRunning: String
    val aiNewChat: String
    val aiHistoryTitle: String
    val aiHistoryEmpty: String
    val aiClearAllHistory: String
    val aiClearAllHistoryTitle: String
    val aiClearAllHistoryBody: String
    fun aiMessageCount(count: Int): String
    val aiCurrentSessionTag: String
    val aiDefaultSessionTitle: String
    val aiFetchModels: String
    val aiFetchingModels: String
    val aiSuggestedModelsLabel: String
    val aiSettingsTitle: String
    val aiSettingsSubtitleUnconfigured: String
    val aiSettingsSecurityNote: String
    val aiOpenAssistant: String
    val aiConfigure: String
    val aiProviderLabel: String
    val aiBaseUrlLabel: String
    val aiModelLabel: String
    val aiApiKeyLabel: String
    val aiApiKeyKeepHint: String
    val aiApiKeyPlaceholder: String
    val aiCustomInstructionLabel: String
    val aiCustomInstructionPlaceholder: String
    val aiTestConnection: String
    val aiTestingConnection: String
    val aiTestSuccess: String
    val aiSaveConfig: String
    val aiClearKey: String
    val aiKeyCleared: String
    val aiConfigSaved: String

    fun materialStatusLabel(status: MaterialStatus): String = when (status) {
        MaterialStatus.UNOPENED -> statusUnopened
        MaterialStatus.IN_USE -> statusInUse
        MaterialStatus.USED_UP -> statusUsedUp
        MaterialStatus.DISCARDED -> statusDiscarded
        MaterialStatus.LOOSE -> statusLoose
    }

    fun detachability(isDetachable: Boolean): String = if (isDetachable) detachable else nonDetachable
}

object ZhStrings : AppStrings {
    override val isEnglish = false
    override val ok = "确定"
    override val cancel = "取消"
    override val save = "保存"
    override val confirm = "确认"
    override val delete = "删除"
    override val edit = "修改"
    override val back = "返回"
    override val close = "关闭"
    override val retry = "重试"
    override val clear = "清除"
    override val clearFilters = "清除筛选"
    override val all = "全部"
    override val add = "新增"
    override val done = "完成"
    override val skip = "跳过"
    override val next = "下一步"
    override val undo = "撤回"
    override val copy = "复制"
    override val copied = "已复制"
    override val view = "查看"
    override val bind = "绑定"
    override val none = "无"
    override val moreOptions = "更多操作"
    override val loading = "加载中…"
    override val selectPlaceholder = "请选择"
    override val appName = "材小管"
    override val tabInbound = "入库"
    override val eyebrowInbound = "NEW SPOOL"
    override val titleInbound = "登记入库"
    override val tabConsume = "消耗"
    override val eyebrowConsume = "PRINT LOG"
    override val titleConsume = "消耗台账"
    override val tabInventory = "库存"
    override val eyebrowInventory = "STOCK ROOM"
    override val titleInventory = "耗材仓库"
    override val tabStats = "数据"
    override val eyebrowStats = "INSIGHTS"
    override val titleStats = "统计洞察"
    override val tabSettings = "设置"
    override val eyebrowSettings = "WORKSHOP"
    override val titleSettings = "工坊设置"
    override val detachable = "可拆"
    override val nonDetachable = "不可拆"
    override val detachableDesc = "用尽自动回到空闲"
    override val nonDetachableDesc = "用尽后标记为停用"
    override val statusUnopened = "未拆封"
    override val statusInUse = "已使用"
    override val statusUsedUp = "已用尽"
    override val statusDiscarded = "已废弃"
    override val statusLoose = "散盘"
    override val spoolAvailable = "空闲"
    override val spoolBound = "已绑定"
    override val spoolExhausted = "已用尽"
    override val pendingInbound = "待入库"
    override val selectSpec = "选择耗材规格"
    override val noColorSelected = "未选颜色"
    override val brand = "品牌"
    override val color = "颜色"
    override val type = "种类"
    override val subtype = "子项"
    override val perRollWeight = "单卷"
    override val customWeight = "自定义…"
    override val rolls = "卷数"
    override val spool = "料盘"
    override val noSpool = "无料盘"
    override fun selectedSpoolsCount(count: Int) = "已选 $count 个"
    override val unitPrice = "单卷价"
    override val totalPrice = "总价"
    override val notePlaceholder = "备注（可选，如采购批次或来源）"
    override val noteLabel = "备注"
    override fun summaryRollsWeight(rolls: Int, weightKg: String) = "共 $rolls 卷 · $weightKg kg"
    override val confirmInbound = "确认入库"
    override val savingInbound = "入库中…"
    override val returnToEdit = "返回修改"
    override val confirmInboundTitle = "确认入库"
    override val labelBrand = "耗材品牌"
    override val labelType = "耗材种类"
    override val labelSubtype = "耗材子项"
    override val labelColor = "耗材颜色"
    override val labelUnitWeight = "单卷重量"
    override val labelRolls = "卷数"
    override val labelTotalWeight = "总重量"
    override val labelUnitPrice = "单卷价格"
    override val labelAvgUnitPrice = "单卷均价"
    override val labelInboundDate = "入库日期"
    override val labelNote = "备注"
    override val configureSpoolsTitle = "配置料盘"
    override val configureSpoolsSubtitle = "一键预设或点按单卷精细配置"
    override fun spoolSummaryLine(none: Int, newCount: Int, existing: Int) =
        "无盘 $none · 新盘 $newCount · 已有 $existing"
    override val presetAllNone = "全部无盘"
    override val presetAllNewOem = "全用原厂盘"
    override val presetAutoIdle = "自动选空盘"
    override val presetBatchNew = "统一新盘"
    override fun rollItemTitle(index: Int) = "第 ${index + 1} 卷"
    override val batchNewTitle = "统一配置新盘"
    override fun editRollSpoolTitle(index: Int) = "第 ${index + 1} 卷料盘"
    override val spoolModeNone = "无料盘"
    override val spoolModeNew = "新料盘"
    override val spoolModeExisting = "已有空盘"
    override val spoolNoneHint = "此卷以散盘 / 未装盘方式入库，后续开始使用时可随时绑定料盘。"
    override fun spoolNewSummary(name: String, detachable: Boolean) =
        "新建 $name · ${if (detachable) "可拆" else "不可拆"}"
    override val spoolTypeUnavailable = "所选种类已不可用"
    override val spoolUnavailable = "所选料盘已不可用"
    override val applyConfig = "确认配置"
    override val applyRollConfig = "应用此配置"
    override val searchSpoolPlaceholder = "搜索盘号、类型或代号"
    override val loadIdleFailed = "读取可用料盘失败"
    override fun loadedSpoolSummary(loaded: Int, total: Int) = "已显示 $loaded / 共 $total 个空闲料盘"
    override fun selectedPrefix(name: String) = "已选：$name"
    override val noIdleSpools = "暂无可绑定的空闲料盘"
    override val noMatchingIdleSpools = "没有匹配的空闲料盘"
    override val noIdleSpoolsOnPage = "当前页无可选空盘，可继续加载更多"
    override val loadMoreIdleSpools = "加载更多空闲料盘"
    override val loadingMore = "正在加载…"
    override val spoolTypeLabel = "料盘种类"
    override val addSpoolTypeFirst = "请先在设置中添加料盘种类"
    override val spoolTypeHint = "选择登记后生成连续新盘号"
    override val todayUsage = "今日消耗"
    override val estCost = "折合花费"
    override val noRecordsYet = "暂无"
    override fun countRecords(count: Int) = "$count 笔"
    override val allRecords = "全部记录"
    override fun totalRecordsCount(total: Int) = "共 $total 条"
    override val loadingRecords = "正在读取消耗记录…"
    override val emptyConsumeTitle = "暂无消耗记录"
    override val emptyConsumeDesc = "点击上方「添加消耗」，按颜色、品牌或种类快速选择耗材"
    override val addConsume = "添加消耗"
    override val today = "今天"
    override val yesterday = "昨天"
    override fun remainingShort(grams: Int) = "余 $grams g"
    override val adjustAmount = "调整数量"
    override val deleteRecord = "删除记录"
    override val uneditable = "不可调整"
    override fun loadMoreConsumes(shown: Int, total: Int) = "加载更早的消耗（已显示 $shown / 共 $total 条）"
    override fun allConsumesShown(total: Int) = "已显示全部 $total 条消耗记录"
    override val loadingOlderConsumes = "正在加载更早的消耗…"
    override val deleteConsumeTitle = "删除消耗记录"
    override val deleteConsumeIrreversible = "此操作不可撤销。"
    override val deleting = "删除中…"
    override val quickSelect = "快速选择"
    override val quickSelectSubtitle = "选择颜色、品牌或种类，快速定位耗材"
    override val quickSelectHint = "选择任意颜色、品牌或种类，即可筛选出可消耗的耗材"
    override val clearPick = "清除条件"
    override val filtering = "正在筛选…"
    override val queryingRolls = "正在查询符合条件的耗材"
    override val noMatchingRolls = "请调整或清除筛选条件后重试"
    override val noConsumableRollsTitle = "暂无可消耗耗材"
    override val noConsumableRollsDesc = "请先在入库页登记耗材，或确认耗材仍有剩余"
    override val changeMaterial = "更换耗材"
    override fun remainingGramsTitle(grams: Int) = "剩余 $grams g"
    override val afterConsume = "消耗后"
    override val usedUpPreset = "用尽"
    override val consumeInputLabel = "本次消耗"
    override fun confirmConsume(grams: Int?) = if (grams != null) "确认消耗 $grams g" else "确认消耗"
    override val savingConsume = "登记中…"
    override val adjustConsumeTitle = "调整消耗数量"
    override val adjustAfterRemaining = "调整后剩余"
    override val adjustUnchanged = "数量未变化"
    override fun adjustRange(min: Int, max: Int) = "可调整范围 $min–$max g"
    override val adjustInputLabel = "调整后本次消耗"
    override fun confirmAdjust(grams: Int?) = if (grams != null) "确认调整为 $grams g" else "确认调整"
    override val adjustHint = "调整会同步更新该卷剩余量与数据统计"
    override val spoolRequiredTitle = "先绑定料盘"
    override val spoolRequiredDesc = "将耗材标为「已使用」前，请先绑定一个料盘。"
    override val bindAndSave = "绑定并保存"
    override val bindingSpool = "绑定中…"
    override val existingIdle = "已有空盘"
    override val registerNew = "登记新盘"
    override val subTabMaterials = "耗材"
    override val subTabSpools = "料盘"
    override val remainingTotal = "剩余总量"
    override fun rollsAndTypes(rolls: Int, types: Int) = "$rolls 卷 · $types 种"
    override val estValue = "库存估值"
    override val searchInventoryPlaceholder = "搜索品牌 / 颜色 / 单号 / 料盘"
    override val statusFilter = "状态"
    override fun groupsAndRolls(groups: Int, rolls: Int) = "$groups 组 · $rolls 卷"
    override fun shownGroups(shown: Int) = " · 已显示 $shown 组"
    override val emptyInventoryTitle = "暂无库存"
    override val emptyInventoryDesc = "去「入库」登记第一份耗材吧"
    override val noMatchInventoryTitle = "没有找到匹配的库存"
    override val noMatchInventoryDesc = "清除筛选或换个关键词"
    override val deleteGroup = "删除整组"
    override fun discardReasonPrefix(reason: String) = "废弃原因：$reason"
    override val bindSpoolLabel = "绑定料盘"
    override val unregisteredSpool = "未登记料盘"
    override fun loadMoreGroups(shown: Int, total: Int) = "加载更多分组（已显示 $shown / $total 组）"
    override fun loadMoreRolls(shown: Int, total: Int) = "加载更多单卷（已显示 $shown / $total 卷）"
    override val restoreLoose = "恢复散盘"
    override val editInfo = "编辑信息"
    override val changeStatus = "调整状态"
    override fun currentRemainingPct(pct: Int) = "当前余量 · $pct%"
    override fun totalRollWeight(grams: Int) = "单卷共 $grams g"
    override val fullTicketNo = "完整入库单号"
    override val confirmBind = "确认绑定"
    override val bindSpoolTitle = "绑定料盘"
    override val searchSpoolInvPlaceholder = "搜索盘号 / 种类 / 绑定耗材品牌或颜色"
    override val spoolIdle = "空闲"
    override val spoolBoundShort = "已绑"
    override val spoolUsedUp = "用尽"
    override val newSpoolBtn = "新增"
    override val noSpoolsTitle = "暂无料盘"
    override val noSpoolsDesc = "点击右上角「新增」可一次批量登记空盘"
    override val noMatchSpoolsTitle = "没有匹配的料盘"
    override val noMatchSpoolsDesc = "点按上方状态卡或清除筛选查看全部"
    override val readyToBind = "可立即绑定耗材"
    override val nonDetachableUsedUpHint = "不可拆盘已用尽 · 点按可手动启用"
    override val addSpoolTitle = "新增料盘"
    override val registerCount = "登记数量"
    override fun registerSpoolBtn(count: Int) = if (count == 1) "登记 1 个料盘" else "批量登记 $count 个料盘"
    override fun spoolMatchSummary(total: Int, shown: Int) = "匹配 $total 个 · 已加载 $shown 个 · 点按盘卡快速管理"
    override fun loadMoreSpools(shown: Int, total: Int) = "加载更多料盘（已显示 $shown / $total 条）"
    override val boundDetails = "详情"
    override val spoolProps = "料盘属性"
    override val detachOption = "可拆（用尽回空闲）"
    override val nonDetachOption = "不可拆（用尽停用）"
    override val bindMaterial = "绑定耗材"
    override val releaseSpool = "退绑料盘"
    override val reactivateSpool = "手动启用"
    override val deleteThisSpool = "删除此料盘"
    override val releaseTargetLabel = "退绑后原耗材转为"
    override val releaseReasonLabel = "退绑原因"
    override val reactivateReasonLabel = "启用原因"
    override val previewEffectLabel = "操作后效果"
    override val confirmRelease = "确认退绑"
    override val confirmReactivate = "确认启用"
    override fun reverseBindTitle(number: String) = "为 $number 绑定耗材"
    override val noBindableItems = "暂无可绑定的未装盘耗材"
    override val noMatchBindable = "没有找到匹配的耗材"
    override val colorStock = "颜色库存"
    override val noStock = "暂无库存"
    override fun colorCount(count: Int) = "$count 种颜色"
    override val emptyColorStock = "还没有带余量的耗材，入库后这里会按颜色显示库存。"
    override val colorStockFootnote = "竖条以最多颜色为 100% · 点按查看详情 · 多色卷不计入"
    override fun rollShort(rolls: Int) = "${rolls}卷"
    override val consumptionOverview = "消耗总览"
    override val usageAndCost = "用量 · 花费"
    override fun avgDaily(grams: Long, cost: String) = "日均 $grams g · 折合 $cost/天"
    override val noPrevUsage = "上期无消耗"
    override fun vsPrev(range: String) = "较前 $range"
    override val metricUsage = "用量"
    override val metricCost = "金额"
    override val chartAvgLabel = "平均"
    override val noUsageData = "暂无消耗"
    override val tapBarDaily = "点按柱条查看当日消耗明细"
    override val tapBarMonthly = "点按柱条查看当月消耗明细"
    override val priceTrends = "价格走势"
    override val priceUnit = "元/kg"
    override val noPriceRecords = "暂无采购价格记录"
    override fun avgPrice(price: String, rolls: Int) = "均价 $price/kg · $rolls 卷"
    override val purchaseRecords = "采购记录"
    override fun purchaseCount(count: Int) = "$count 笔"
    override val firstPurchase = "首次"
    override val flatPrice = "持平"
    override val backToStats = "返回数据统计"
    override val priceDetailTitle = "采购记录"
    override val colorDetailTitle = "颜色库存详情"
    override val bucketDetailTitle = "消耗明细"
    override fun rangeLabel(range: StatsRange) = range.label
    override fun chartTitle(range: StatsRange, daily: Boolean, isCost: Boolean, useKg: Boolean): String {
        val unit = when {
            isCost -> "元"
            useKg -> "kg"
            else -> "g"
        }
        val gran = if (daily) "每日" else "每月"
        return "近 ${range.label}${gran}消耗（$unit）"
    }
    override val appearance = "外观主题"
    override val themeSystem = "跟随系统"
    override val themeLight = "浅色"
    override val themeDark = "深色"
    override val dynamicColor = "动态配色"
    override val dynamicColorOn = "已跟随系统壁纸取色"
    override val dynamicColorOff = "使用清植浅绿品牌配色"
    override val language = "语言"
    override val langSystem = "跟随系统"
    override val langZh = "中文"
    override val langEn = "English"
    override val autoUpdate = "自动更新"
    override fun currentVersion(version: String) = "当前版本 v$version"
    override val wifiOnlyAuto = "仅 Wi-Fi 自动下载"
    override val wifiOnlyOn = "移动网络下仅提醒，手动确认后下载"
    override val wifiOnlyOff = "任何网络下均自动下载安装包"
    override val checkUpdates = "检查更新"
    override val checkingUpdates = "正在检查更新…"
    override fun upToDate(version: String) = "已是最新版本 v$version。"
    override val downloadNew = "下载新版本"
    override val downloadCellular = "使用流量下载"
    override val cancelDownload = "取消下载"
    override val installNow = "立即安装"
    override val retryDownload = "重试下载"
    override val retryCheck = "重试检查"
    override val dictionariesTitle = "基础字典"
    override val dictionariesSubtitle = "管理入库可选字典与料盘种类，改名同步历史库存"
    override val dictBrands = "耗材品牌"
    override val dictTypes = "耗材种类"
    override val dictSubtypes = "耗材子项"
    override val dictColors = "耗材颜色"
    override val dictSpoolTypes = "料盘种类"
    override fun dictCount(count: Int) = "$count 项"
    override val backupTitle = "备份与恢复"
    override val backupDesc = "在本机导出经口令加密的 .mmbak 备份，或从备份文件导入并覆盖恢复。全程离线、无需网络或存储权限。导入会覆盖当前全部数据，请谨慎操作。"
    override val exportBackup = "导出加密备份"
    override val importBackup = "导入并恢复"
    override val backupBusy = "正在处理备份，请稍候…"
    override fun backupHint(minLen: Int) = "备份口令至少 $minLen 个字符；口令不会上传或保存，忘记后备份无法恢复。"
    override val guideTitle = "新手引导"
    override val guideSubtitle = "重置并重新查看使用流程与料盘说明"
    override val aboutTitle = "关于"
    override fun aboutSubtitle(version: String) = "材小管 · 版本 $version"
    override val guideStartApp = "开始使用材小管"
    override val guideS1Eyebrow = "MATERIALMATE · 材小管"
    override val guideS1Title = "让每一卷耗材\n都井井有条"
    override val guideS1Body = "专为 3D 打印室打造的离线管家，无需登录，开箱即用。现在支持蓝牙智能称重与 AI 仓库助手，管理更顺滑。"
    override val guideS1Chips = listOf("蓝牙称重", "AI 助手", "纯离线", "加密备份")
    override val guideS2Eyebrow = "SMART INBOUND"
    override val guideS2Title = "一次填好，自动拆卷建档"
    override val guideS2Body = "选定规格与单卷价，自动生成逐卷唯一单号。批量入库还能一键「全用原厂盘」或「自动选空盘」。"
    override val guideS2SampleTitle = "拓竹 · PLA-Basic"
    override val guideS2SampleSub = "3 卷 · ¥159.00"
    override val guideS2ChipWeight = "1 kg × 3"
    override val guideS2ChipPrice = "自动互算 ¥"
    override val guideS2FanLeft = "红 · PLA-Matte"
    override val guideS2FanRight = "蓝 · PETG"
    override val guideS3Eyebrow = "SPOOL ECOSYSTEM"
    override val guideS3Title = "料盘三态流转，一眼看清"
    override val guideS3Body = "点顶部数字快筛状态；点开盘卡即可直接绑耗材、跳转详情、改可拆属性，或单页预览完成退绑与启用。"
    override val guideS3OrbIdle = "空闲" to "可绑定"
    override val guideS3OrbBound = "已绑定" to "使用中"
    override val guideS3OrbUsedUp = "已用尽" to "不可拆"
    override val guideS3Hints = listOf("可拆盘自动回空闲", "点击跳转耗材详情", "填原因可手动启用")
    override val guideS4Eyebrow = "EFFORTLESS LOGGING"
    override val guideS4Title = "按色快选，记错秒撤回"
    override val guideS4Body = "无需翻找长单号，按颜色、品牌或种类一点即扣。登记后底部立即撤回，历史记录也随时可改可删。"
    override val guideS4UndoTitle = "已消耗 150 g"
    override val guideS4UndoSub = "拓竹 PLA-Basic · 余 850 g"
    override val guideS5Eyebrow = "INSIGHTS & PRIVACY"
    override val guideS5Title = "趋势鲜明，数据本地加密"
    override val guideS5Body = "色卡墙、消耗总览与采购折线一目了然；支持离线加密备份 .mmbak，设置页可随时重新打开本指南。"
    override val guideS5ChipBackup = ".mmbak 离线加密"
    override val guideS5ChipWall = "色卡墙"
    override val guideScaleEyebrow = "NEW · BLE SMART SCALE"
    override val guideScaleTitle = "入库称毛重，消耗放秤即记"
    override val guideScaleBody = "搭配开源蓝牙智能称实现全链路重量管理：入库时整盘称重自动锁定空盘皮重，打印消耗后放上称直读毛重并一键同步余量。原手动记录完整保留。"
    override val guideScaleChipBle = "BLE 实时同步"
    override val guideScaleChipManual = "保留手动快记"
    override val guideScaleReadoutGross = "毛重 940 g"
    override val guideScaleReadoutTare = "皮重 −250 g"
    override val guideScaleReadoutSync = "−160 g 自动同步 ✓"
    override val guideAiEyebrow = "NEW · AI ASSISTANT"
    override val guideAiTitle = "对话查仓库，写前必确认"
    override val guideAiBody = "接入你自己的 OpenAI 兼容模型，一句话总结库存、预测备货与估算预算。所有入库、消耗与删除操作必须经你点击确认后执行。"
    override val guideAiChipKeystore = "Keystore 加密"
    override val guideAiPromptSample = "帮我分析近 30 天消耗与备货预算"
    override val guideAiConfirmTitle = "待确认写操作"
    override val guideAiConfirmSub = "入库 2 卷 · 拓竹 PLA"
    override val scaleTitle = "蓝牙智能称"
    override val scaleSubtitleDisconnected = "未连接 · 支持演示模式"
    override val scaleSubtitleScanning = "正在扫描蓝牙称…"
    override val scaleSubtitleConnecting = "正在连接…"
    override val scaleSubtitleConnected = "已实时连接"
    override val scaleSubtitleDemo = "演示模式（模拟读数）"
    override val scaleEntryTitle = "蓝牙智能称重"
    override val scaleEntryDisconnected = "放盘即测净重，自动记消耗 · 点按连接或体验演示"
    override val scaleEntryDemo = "演示模式运行中 · 点按进入实时同步"
    override val scaleEntryOpen = "进入"
    override val scaleSettingsTitle = "蓝牙智能称"
    override val scaleSettingsDesc = "搭配 ESP32-C3 + HX711 开源低成本智能称，支持远程去皮、2 步校准与料盘皮重记忆"
    override val scaleSettingsLastPrefix = "上次连接："
    override val scaleStatusStable = "读数稳定"
    override val scaleStatusSettling = "稳定中…"
    override val scaleStatusOffline = "等待连接"
    override val scaleGrossLabel = "毛重"
    override val scaleTareLabel = "料盘皮重"
    override val scaleNetLabel = "线材净重"
    override val scaleBtnTare = "去皮"
    override val scaleBtnCalibrate = "校准"
    override val scaleBtnScan = "扫描蓝牙称"
    override val scaleBtnStopScan = "停止扫描"
    override val scaleBtnDisconnect = "断开"
    override val scaleBtnDemo = "演示模式（无硬件体验）"
    override val scaleBtnExitDemo = "退出模拟"
    override val scaleBtnReconnect = "重连上次设备"
    override val scaleShowAllBle = "显示全部 BLE 设备"
    override val scaleDevicesHeader = "发现的设备"
    override val scaleNoDevicesYet = "暂未发现 MM-Scale 设备。请确认称已通电，或先点击下方「演示模式」体验。"
    override val scaleDemoPanelTitle = "模拟称重控制台"
    override val scaleDemoPanelHint = "拖动滑块或点快捷预设，模拟把料卷放上实体称（约 0.5 秒自动稳定）"
    override val scalePickRollTitle = "选择要称重的料卷"
    override val scalePickRollEmpty = "尚未选择料卷"
    override val scalePickRollHint = "按颜色、品牌或种类筛选，或保持原手动快记"
    override val scaleChangeRoll = "更换"
    override val scaleTareCardTitle = "空盘皮重"
    override val scaleTareUseCurrent = "当前读数设为皮重"
    override val scaleTarePresetZero = "0 g 已去皮"
    override val scaleTareInputLabel = "自定义皮重 (g)"
    override val scaleRememberedForSpool = "已自动记忆此料盘种类皮重"
    override val scaleRememberedFromInbound = "已按本卷入库毛重锁定皮重"
    override fun scaleInboundGrossBadge(grossGrams: Int, tareGrams: Int) =
        "入库毛重 $grossGrams g · 锁定皮重 $tareGrams g"
    override fun scaleGrossDiffLine(currentGross: Int, initialGross: Int): String {
        val diff = currentGross - initialGross
        val sign = if (diff > 0) "+" else ""
        return "实测毛重 $currentGross g（较入库毛重 $initialGross g：$sign$diff g）"
    }
    override val inboundGrossLabel = "入库毛重（耗材+料盘）"
    override val inboundGrossPlaceholder = "选填 · 放秤直读 (g)"
    override val inboundGrossInlinePlaceholder = "入库毛重 · 含料盘 (g)"
    override fun inboundTareShortChip(tareGrams: Int) = "锁皮 $tareGrams g"
    override fun inboundGrossMinChip(minGrams: Int) = "≥ $minGrams g"
    override fun inboundGrossDerivedHint(tareGrams: Int) =
        "已自动推算空盘皮重 $tareGrams g，后续消耗放秤自动扣重"
    override fun inboundGrossTooLowHint(minGrams: Int) =
        "入库毛重需 ≥ 单卷净重（$minGrams g），请含料盘一起称重"
    override fun inboundScaleUseLive(grossGrams: Int) = "采纳 $grossGrams g"
    override val inboundScaleConnect = "蓝牙称重"
    override val labelInboundGross = "入库毛重"
    override val scaleBookLabel = "账面余量"
    override val scaleMeasuredNetLabel = "实测净重"
    override val scaleClampedWarning = "净重超过单卷额定重量，已按整卷上限封顶"
    override val scaleModeNoChange = "与账面一致，无需同步"
    override fun scaleSyncConsumeCta(grams: Int) = "确认同步消耗 $grams g"
    override fun scaleSyncEmptyCta(grams: Int) = "同步消耗 $grams g 并标为已用尽"
    override fun scaleSyncCalibrateCta(netGrams: Int) = "校准账面余量至 $netGrams g"
    override val scaleSyncNeedRoll = "请先选择要称重的料卷"
    override val scaleSyncNeedDevice = "请连接蓝牙称或开启演示模式"
    override val scaleSessionHistoryTitle = "本次称重同步记录"
    override val scaleCalibrateTitle = "两步精度校准"
    override val scaleCalibrateStep1 = "1. 清空托盘，点击「设为零点」完成去皮。"
    override val scaleCalibrateStep2 = "2. 放上已知重量的物体（如 500 g 矿泉水或 1000 g 新料卷），输入克数并保存。"
    override val scaleCalibrateWeightLabel = "已知砝码重量 (g)"
    override val scaleCalibrateSave = "保存校准"
    override val scaleCalibrateReset = "恢复默认校准"
    override val scaleGuideTitle = "智能称硬件与配对说明"
    override val scaleGuideBody = "本功能配套开源蓝牙智能耗材称（ESP32-C3 + YZC-131 5kg + HX711，免焊全 M4 结构，USB-C 供电），形成从入库到消耗的闭环重量管理：\n\n1. 入库称毛重：新料卷连同料盘一起上称，系统自动推算并锁定精确空盘皮重（毛重 − 净重）。\n2. 消耗称毛重：打印后放上称直读当前毛重，自动调用该卷锁定皮重算出剩余净重与本次消耗，一键同步。\n3. 原有手动入库、添加消耗、调整、删除与撤回功能完整保留。"
    override val aiButtonLabel = "AI 助手"
    override val aiTitle = "AI 仓库助手"
    override val aiSubtitleUnconfigured = "未配置 API Key"
    override val aiUnconfiguredTitle = "请先配置你的 AI API Key"
    override val aiUnconfiguredBody = "支持 DeepSeek、OpenAI、通义千问、Gemini、硅基流动、智谱及任何 OpenAI 兼容 HTTPS 接口。密钥仅使用 Android 系统 Keystore 加密保存在本机，不会上传至仓库或写入 .mmbak 备份。"
    override val aiConfigureNow = "去配置 API Key"
    override val aiWelcomeTitle = "有什么可以帮你？"
    override val aiWelcomeBody = "我可以查阅库存、消耗与价格数据并给出备货建议；执行入库、消耗、删除等写操作前，一定会先弹窗请你确认。"
    override val aiPromptSummaryTitle = "库存与消耗总结"
    override val aiPromptSummaryText = "请帮我总结当前仓库库存情况，以及近 30 天的消耗趋势和花费。"
    override val aiPromptRestockTitle = "未来备货建议"
    override val aiPromptRestockText = "请结合我近 30 天消耗速度、当前库存余量和历史采购单价，给我接下来的备货购买建议和预算估算。"
    override val aiPromptConsumeTitle = "登记一次消耗"
    override val aiPromptConsumeText = "帮我查一下目前在用的料卷，我要登记一次耗材消耗。"
    override val aiPromptInboundTitle = "新增批量入库"
    override val aiPromptInboundText = "帮我准备一次新耗材入库，请先问我规格、颜色、卷数和价格，然后弹出确认卡片。"
    override val aiInputPlaceholder = "问库存、要备货建议，或让助手准备操作…"
    override val aiSend = "发送"
    override val aiStop = "停止"
    override val aiClearChatTitle = "清空对话记录"
    override val aiClearChatBody = "这会清除本机保存的 AI 聊天记录，不会影响仓库库存数据或已保存的 API Key。"
    override val aiConfirmAction = "确认执行"
    override val aiCancelAction = "取消"
    override val aiRiskNormal = "需人工确认"
    override val aiRiskDestructive = "敏感操作"
    override val aiActionExecuted = "已确认执行"
    override val aiActionCancelled = "已取消"
    override val aiActionFailed = "执行失败"
    override val aiActionExecuting = "执行中…"
    override fun aiBatchPendingHeader(count: Int) = "共 $count 项待确认操作"
    override val aiConfirmAll = "全部确认执行"
    override val aiCancelAll = "全部取消"
    override val aiBatchRunning = "正在批量执行…"
    override val aiNewChat = "新建对话"
    override val aiHistoryTitle = "历史对话"
    override val aiHistoryEmpty = "暂无历史对话"
    override val aiClearAllHistory = "清空全部"
    override val aiClearAllHistoryTitle = "清空全部历史对话"
    override val aiClearAllHistoryBody = "将删除本机保存的全部 AI 历史对话记录，不影响仓库数据与已保存的 API Key。"
    override fun aiMessageCount(count: Int) = "$count 条消息"
    override val aiCurrentSessionTag = "当前"
    override val aiDefaultSessionTitle = "新对话"
    override val aiFetchModels = "拉取可用模型"
    override val aiFetchingModels = "拉取中…"
    override val aiSuggestedModelsLabel = "推荐模型（点击填入）"
    override val aiSettingsTitle = "AI 助手配置"
    override val aiSettingsSubtitleUnconfigured = "自带 API Key · 本机加密保存"
    override val aiSettingsSecurityNote = "API Key 仅通过 Android Keystore 加密存储在本机私有目录，不包含在源码、APK、.mmbak 备份或云备份中。"
    override val aiOpenAssistant = "打开 AI 助手"
    override val aiConfigure = "配置"
    override val aiProviderLabel = "服务商预设"
    override val aiBaseUrlLabel = "API 地址（仅限 HTTPS）"
    override val aiModelLabel = "模型名称"
    override val aiApiKeyLabel = "API Key"
    override val aiApiKeyKeepHint = "留空则保留当前已加密保存的 Key"
    override val aiApiKeyPlaceholder = "粘贴你的 API Key"
    override val aiCustomInstructionLabel = "自定义偏好（可选）"
    override val aiCustomInstructionPlaceholder = "例如：优先推荐性价比高的国产品牌、备货周期按 45 天算…"
    override val aiTestConnection = "测试连接"
    override val aiTestingConnection = "测试中…"
    override val aiTestSuccess = "连接成功"
    override val aiSaveConfig = "保存配置"
    override val aiClearKey = "清除 Key"
    override val aiKeyCleared = "已清除本机保存的 API Key"
    override val aiConfigSaved = "AI 配置已保存"
}

object EnStrings : AppStrings {
    override val isEnglish = true
    override val ok = "OK"
    override val cancel = "Cancel"
    override val save = "Save"
    override val confirm = "Confirm"
    override val delete = "Delete"
    override val edit = "Edit"
    override val back = "Back"
    override val close = "Close"
    override val retry = "Retry"
    override val clear = "Clear"
    override val clearFilters = "Clear Filters"
    override val all = "All"
    override val add = "Add"
    override val done = "Done"
    override val skip = "Skip"
    override val next = "Next"
    override val undo = "Undo"
    override val copy = "Copy"
    override val copied = "Copied"
    override val view = "View"
    override val bind = "Bind"
    override val none = "None"
    override val moreOptions = "More options"
    override val loading = "Loading…"
    override val selectPlaceholder = "Select"
    override val appName = "MaterialMate"
    override val tabInbound = "Add"
    override val eyebrowInbound = "NEW SPOOL"
    override val titleInbound = "Add Stock"
    override val tabConsume = "Log"
    override val eyebrowConsume = "PRINT LOG"
    override val titleConsume = "Usage Log"
    override val tabInventory = "Stock"
    override val eyebrowInventory = "STOCK ROOM"
    override val titleInventory = "Inventory"
    override val tabStats = "Stats"
    override val eyebrowStats = "INSIGHTS"
    override val titleStats = "Insights"
    override val tabSettings = "More"
    override val eyebrowSettings = "WORKSHOP"
    override val titleSettings = "Settings"
    override val detachable = "Reusable"
    override val nonDetachable = "Fixed"
    override val detachableDesc = "Returns to Idle when used up"
    override val nonDetachableDesc = "Marks Exhausted when used up"
    override val statusUnopened = "Sealed"
    override val statusInUse = "In Use"
    override val statusUsedUp = "Empty"
    override val statusDiscarded = "Discarded"
    override val statusLoose = "Loose"
    override val spoolAvailable = "Idle"
    override val spoolBound = "Bound"
    override val spoolExhausted = "Exhausted"
    override val pendingInbound = "Draft"
    override val selectSpec = "Select Filament Spec"
    override val noColorSelected = "No color"
    override val brand = "Brand"
    override val color = "Color"
    override val type = "Type"
    override val subtype = "Subtype"
    override val perRollWeight = "Size"
    override val customWeight = "Custom…"
    override val rolls = "Rolls"
    override val spool = "Spool"
    override val noSpool = "Unspooled"
    override fun selectedSpoolsCount(count: Int) = "$count assigned"
    override val unitPrice = "Unit ¥"
    override val totalPrice = "Total ¥"
    override val notePlaceholder = "Note (optional, batch or source)"
    override val noteLabel = "Note"
    override fun summaryRollsWeight(rolls: Int, weightKg: String) =
        "$rolls roll${if (rolls == 1) "" else "s"} · $weightKg kg"
    override val confirmInbound = "Add Stock"
    override val savingInbound = "Adding…"
    override val returnToEdit = "Edit"
    override val confirmInboundTitle = "Confirm Stock In"
    override val labelBrand = "Brand"
    override val labelType = "Material"
    override val labelSubtype = "Subtype"
    override val labelColor = "Color"
    override val labelUnitWeight = "Roll Weight"
    override val labelRolls = "Rolls"
    override val labelTotalWeight = "Total Wt."
    override val labelUnitPrice = "Unit Price"
    override val labelAvgUnitPrice = "Avg. Unit"
    override val labelInboundDate = "Date"
    override val labelNote = "Note"
    override val configureSpoolsTitle = "Assign Spools"
    override val configureSpoolsSubtitle = "Use a quick preset or tap any roll to customize"
    override fun spoolSummaryLine(none: Int, newCount: Int, existing: Int) =
        "None $none · New $newCount · Idle $existing"
    override val presetAllNone = "Unspooled"
    override val presetAllNewOem = "All OEM New"
    override val presetAutoIdle = "Auto-Fill Idle"
    override val presetBatchNew = "Set All New"
    override fun rollItemTitle(index: Int) = "Roll #${index + 1}"
    override val batchNewTitle = "New Spool for All"
    override fun editRollSpoolTitle(index: Int) = "Roll #${index + 1} Spool"
    override val spoolModeNone = "None"
    override val spoolModeNew = "New Spool"
    override val spoolModeExisting = "Idle Spool"
    override val spoolNoneHint = "Stored without a spool. You can bind one anytime when you start printing."
    override fun spoolNewSummary(name: String, detachable: Boolean) =
        "New $name · ${if (detachable) "Reusable" else "Fixed"}"
    override val spoolTypeUnavailable = "Selected type unavailable"
    override val spoolUnavailable = "Selected spool unavailable"
    override val applyConfig = "Apply"
    override val applyRollConfig = "Save Roll"
    override val searchSpoolPlaceholder = "Search spool ID, type, or code"
    override val loadIdleFailed = "Failed to load idle spools"
    override fun loadedSpoolSummary(loaded: Int, total: Int) = "Showing $loaded of $total idle spools"
    override fun selectedPrefix(name: String) = "Selected: $name"
    override val noIdleSpools = "No idle spools available"
    override val noMatchingIdleSpools = "No matching idle spools"
    override val noIdleSpoolsOnPage = "None on this page. Load more below."
    override val loadMoreIdleSpools = "Load More Idle Spools"
    override val loadingMore = "Loading…"
    override val spoolTypeLabel = "Spool Type"
    override val addSpoolTypeFirst = "Add spool types in Settings first"
    override val spoolTypeHint = "Generates sequential IDs on submit"
    override val todayUsage = "Today"
    override val estCost = "Est. Cost"
    override val noRecordsYet = "None"
    override fun countRecords(count: Int) = "$count log${if (count == 1) "" else "s"}"
    override val allRecords = "All Logs"
    override fun totalRecordsCount(total: Int) = "$total total"
    override val loadingRecords = "Loading usage logs…"
    override val emptyConsumeTitle = "No usage logs yet"
    override val emptyConsumeDesc = "Tap \"Log Use\" above to pick by color, brand, or material"
    override val addConsume = "Log Use"
    override val today = "Today"
    override val yesterday = "Yesterday"
    override fun remainingShort(grams: Int) = "$grams g left"
    override val adjustAmount = "Adjust Amount"
    override val deleteRecord = "Delete Log"
    override val uneditable = "Locked"
    override fun loadMoreConsumes(shown: Int, total: Int) = "Load earlier logs ($shown / $total)"
    override fun allConsumesShown(total: Int) =
        if (total == 1) "1 log shown" else "All $total logs shown"
    override val loadingOlderConsumes = "Loading earlier logs…"
    override val deleteConsumeTitle = "Delete Usage Log"
    override val deleteConsumeIrreversible = "This action cannot be undone."
    override val deleting = "Deleting…"
    override val quickSelect = "Quick Pick"
    override val quickSelectSubtitle = "Pick color, brand, or material to find a roll"
    override val quickSelectHint = "Select any chip above to list matching rolls"
    override val clearPick = "Clear"
    override val filtering = "Filtering…"
    override val queryingRolls = "Finding matching rolls"
    override val noMatchingRolls = "Adjust or clear filters and try again"
    override val noConsumableRollsTitle = "No rolls available"
    override val noConsumableRollsDesc = "Add filament stock first or ensure a roll has grams left"
    override val changeMaterial = "Change"
    override fun remainingGramsTitle(grams: Int) = "$grams g left"
    override val afterConsume = "After"
    override val usedUpPreset = "All"
    override val consumeInputLabel = "Amount Used"
    override fun confirmConsume(grams: Int?) = if (grams != null) "Log $grams g" else "Confirm"
    override val savingConsume = "Logging…"
    override val adjustConsumeTitle = "Adjust Usage"
    override val adjustAfterRemaining = "New Balance"
    override val adjustUnchanged = "No change"
    override fun adjustRange(min: Int, max: Int) = "Allowed range: $min–$max g"
    override val adjustInputLabel = "New Amount Used"
    override fun confirmAdjust(grams: Int?) = if (grams != null) "Update to $grams g" else "Update"
    override val adjustHint = "Roll balance and stats will update automatically"
    override val spoolRequiredTitle = "Bind Spool First"
    override val spoolRequiredDesc = "Assign a spool before marking this roll as In Use."
    override val bindAndSave = "Bind & Save"
    override val bindingSpool = "Binding…"
    override val existingIdle = "Idle Spool"
    override val registerNew = "New Spool"
    override val subTabMaterials = "Filament"
    override val subTabSpools = "Spools"
    override val remainingTotal = "Remaining"
    override fun rollsAndTypes(rolls: Int, types: Int) =
        "$rolls roll${if (rolls == 1) "" else "s"} · $types spec${if (types == 1) "" else "s"}"
    override val estValue = "Est. Value"
    override val searchInventoryPlaceholder = "Search brand, color, ID, or spool"
    override val statusFilter = "Status"
    override fun groupsAndRolls(groups: Int, rolls: Int) =
        "$groups group${if (groups == 1) "" else "s"} · $rolls roll${if (rolls == 1) "" else "s"}"
    override fun shownGroups(shown: Int) = " · $shown shown"
    override val emptyInventoryTitle = "No inventory yet"
    override val emptyInventoryDesc = "Add your first roll from the Add tab"
    override val noMatchInventoryTitle = "No matching stock"
    override val noMatchInventoryDesc = "Clear filters or try another keyword"
    override val deleteGroup = "Delete Group"
    override fun discardReasonPrefix(reason: String) = "Reason: $reason"
    override val bindSpoolLabel = "Bind"
    override val unregisteredSpool = "No spool"
    override fun loadMoreGroups(shown: Int, total: Int) = "Load more groups ($shown / $total)"
    override fun loadMoreRolls(shown: Int, total: Int) = "Load more rolls ($shown / $total)"
    override val restoreLoose = "Restore"
    override val editInfo = "Edit Info"
    override val changeStatus = "Status"
    override fun currentRemainingPct(pct: Int) = "Balance · $pct%"
    override fun totalRollWeight(grams: Int) = "Roll size $grams g"
    override val fullTicketNo = "Full Roll ID"
    override val confirmBind = "Bind Spool"
    override val bindSpoolTitle = "Bind Spool"
    override val searchSpoolInvPlaceholder = "Search spool ID, type, or bound roll"
    override val spoolIdle = "Idle"
    override val spoolBoundShort = "Bound"
    override val spoolUsedUp = "Empty"
    override val newSpoolBtn = "New"
    override val noSpoolsTitle = "No spools yet"
    override val noSpoolsDesc = "Tap \"New\" to register empty spools in batch"
    override val noMatchSpoolsTitle = "No matching spools"
    override val noMatchSpoolsDesc = "Tap a tile above or clear filters"
    override val readyToBind = "Ready to bind filament"
    override val nonDetachableUsedUpHint = "Fixed spool empty · tap to reactivate"
    override val addSpoolTitle = "Add Spools"
    override val registerCount = "Quantity"
    override fun registerSpoolBtn(count: Int) = if (count == 1) "Add 1 Spool" else "Add $count Spools"
    override fun spoolMatchSummary(total: Int, shown: Int) = "$total matched · $shown loaded · tap to manage"
    override fun loadMoreSpools(shown: Int, total: Int) = "Load more ($shown / $total)"
    override val boundDetails = "Details"
    override val spoolProps = "Spool Type"
    override val detachOption = "Reusable (auto-idle)"
    override val nonDetachOption = "Fixed (stops empty)"
    override val bindMaterial = "Bind Filament"
    override val releaseSpool = "Unbind Spool"
    override val reactivateSpool = "Reactivate"
    override val deleteThisSpool = "Delete Spool"
    override val releaseTargetLabel = "Move filament to"
    override val releaseReasonLabel = "Reason"
    override val reactivateReasonLabel = "Reason"
    override val previewEffectLabel = "Preview Effect"
    override val confirmRelease = "Unbind"
    override val confirmReactivate = "Reactivate"
    override fun reverseBindTitle(number: String) = "Bind to $number"
    override val noBindableItems = "No unspooled filament available"
    override val noMatchBindable = "No matching rolls"
    override val colorStock = "By Color"
    override val noStock = "Empty"
    override fun colorCount(count: Int) = "$count color${if (count == 1) "" else "s"}"
    override val emptyColorStock = "No filament left. Stock will appear by color after adding rolls."
    override val colorStockFootnote = "Bars scaled to top color · tap for details · multicolor excluded"
    override fun rollShort(rolls: Int) = "${rolls}R"
    override val consumptionOverview = "Usage Overview"
    override val usageAndCost = "Qty · Cost"
    override fun avgDaily(grams: Long, cost: String) = "$grams g/day · $cost/day"
    override val noPrevUsage = "No prior data"
    override fun vsPrev(range: String) = "vs prev $range"
    override val metricUsage = "Usage"
    override val metricCost = "Cost"
    override val chartAvgLabel = "Avg"
    override val noUsageData = "No usage data"
    override val tapBarDaily = "Tap a bar to view daily usage"
    override val tapBarMonthly = "Tap a bar to view monthly usage"
    override val priceTrends = "Price Trends"
    override val priceUnit = "¥/kg"
    override val noPriceRecords = "No purchase price history"
    override fun avgPrice(price: String, rolls: Int) = "Avg $price/kg · $rolls rolls"
    override val purchaseRecords = "Purchases"
    override fun purchaseCount(count: Int) = "$count order${if (count == 1) "" else "s"}"
    override val firstPurchase = "First"
    override val flatPrice = "Flat"
    override val backToStats = "Back to Stats"
    override val priceDetailTitle = "Purchases"
    override val colorDetailTitle = "Color Details"
    override val bucketDetailTitle = "Usage Details"
    override fun rangeLabel(range: StatsRange) = when (range) {
        StatsRange.AUTO -> "Auto"
        StatsRange.TODAY -> "1D"
        StatsRange.LAST_7_DAYS -> "7D"
        StatsRange.LAST_30_DAYS -> "30D"
        StatsRange.LAST_3_MONTHS -> "3M"
        StatsRange.LAST_6_MONTHS -> "6M"
        StatsRange.LAST_12_MONTHS -> "1Y"
    }
    override fun chartTitle(range: StatsRange, daily: Boolean, isCost: Boolean, useKg: Boolean): String {
        val unit = when {
            isCost -> "¥"
            useKg -> "kg"
            else -> "g"
        }
        val gran = if (daily) "Daily" else "Monthly"
        return "${rangeLabel(range)} $gran ($unit)"
    }
    override val appearance = "Appearance"
    override val themeSystem = "System"
    override val themeLight = "Light"
    override val themeDark = "Dark"
    override val dynamicColor = "Dynamic Color"
    override val dynamicColorOn = "Following wallpaper palette"
    override val dynamicColorOff = "Using signature leaf green"
    override val language = "Language"
    override val langSystem = "System"
    override val langZh = "中文"
    override val langEn = "English"
    override val autoUpdate = "Auto Update"
    override fun currentVersion(version: String) = "Version v$version"
    override val wifiOnlyAuto = "Wi-Fi Only Download"
    override val wifiOnlyOn = "Ask before downloading on mobile data"
    override val wifiOnlyOff = "Auto-download on any network"
    override val checkUpdates = "Check Updates"
    override val checkingUpdates = "Checking…"
    override fun upToDate(version: String) = "You are on the latest v$version."
    override val downloadNew = "Download Update"
    override val downloadCellular = "Download on Cellular"
    override val cancelDownload = "Cancel Download"
    override val installNow = "Install Now"
    override val retryDownload = "Retry Download"
    override val retryCheck = "Retry Check"
    override val dictionariesTitle = "Dictionaries"
    override val dictionariesSubtitle = "Manage brands, materials, colors & spool types"
    override val dictBrands = "Brands"
    override val dictTypes = "Materials"
    override val dictSubtypes = "Subtypes"
    override val dictColors = "Colors"
    override val dictSpoolTypes = "Spool Types"
    override fun dictCount(count: Int) =
        "$count item${if (count == 1) "" else "s"}"
    override val backupTitle = "Backup & Restore"
    override val backupDesc = "Export an encrypted .mmbak file locally or restore from one. Fully offline, no permissions needed. Importing replaces all current data."
    override val exportBackup = "Export"
    override val importBackup = "Restore"
    override val backupBusy = "Processing backup…"
    override fun backupHint(minLen: Int) = "Minimum $minLen characters. Passphrases are never stored or uploaded."
    override val guideTitle = "Welcome Guide"
    override val guideSubtitle = "Reset & replay the interactive walkthrough"
    override val aboutTitle = "About"
    override fun aboutSubtitle(version: String) = "MaterialMate · v$version"
    override val guideStartApp = "Get Started"
    override val guideS1Eyebrow = "MATERIALMATE"
    override val guideS1Title = "Every spool,\nperfectly organized"
    override val guideS1Body = "An offline-first organizer for 3D printing rooms. Now with BLE Smart Scale sync and an AI Warehouse Assistant."
    override val guideS1Chips = listOf("BLE Scale", "AI Assistant", "Offline", "Encrypted")
    override val guideS2Eyebrow = "SMART INBOUND"
    override val guideS2Title = "Fill once, auto-split rolls"
    override val guideS2Body = "Set spec and unit price to generate unique roll IDs. Assign spools in one tap with OEM presets or auto-fill."
    override val guideS2SampleTitle = "Bambu · PLA-Basic"
    override val guideS2SampleSub = "3 rolls · ¥159.00"
    override val guideS2ChipWeight = "1 kg × 3"
    override val guideS2ChipPrice = "Auto ¥ math"
    override val guideS2FanLeft = "Red · Matte"
    override val guideS2FanRight = "Blue · PETG"
    override val guideS3Eyebrow = "SPOOL ECOSYSTEM"
    override val guideS3Title = "Track spools across 3 states"
    override val guideS3Body = "Tap counters to filter. Open any spool card to bind filament, inspect details, or preview unbind & reactivate."
    override val guideS3OrbIdle = "Idle" to "Ready"
    override val guideS3OrbBound = "Bound" to "In Use"
    override val guideS3OrbUsedUp = "Empty" to "Fixed"
    override val guideS3Hints = listOf("Reusable returns to Idle", "Tap to open roll details", "Add reason to reactivate")
    override val guideS4Eyebrow = "EFFORTLESS LOGGING"
    override val guideS4Title = "Pick by color, undo in a tap"
    override val guideS4Body = "Skip long IDs—tap color, brand, or material to log grams. Undo instantly or adjust and delete logs anytime."
    override val guideS4UndoTitle = "Logged 150 g"
    override val guideS4UndoSub = "Bambu PLA-Basic · 850 g left"
    override val guideS5Eyebrow = "INSIGHTS & PRIVACY"
    override val guideS5Title = "Clear trends, local encryption"
    override val guideS5Body = "Explore color walls, usage trends, and price history. Keep data safe with offline .mmbak backups—replay this guide anytime."
    override val guideS5ChipBackup = ".mmbak backup"
    override val guideS5ChipWall = "Color Wall"
    override val guideScaleEyebrow = "NEW · BLE SMART SCALE"
    override val guideScaleTitle = "Weigh at check-in & consume"
    override val guideScaleBody = "End-to-end weight management with an open-source BLE scale: weigh full spools at check-in to auto-lock exact tare, then drop back on after printing to sync usage. Manual logging stays intact."
    override val guideScaleChipBle = "Live BLE Sync"
    override val guideScaleChipManual = "Manual Kept"
    override val guideScaleReadoutGross = "Gross 940 g"
    override val guideScaleReadoutTare = "Tare −250 g"
    override val guideScaleReadoutSync = "−160 g synced ✓"
    override val guideAiEyebrow = "NEW · AI ASSISTANT"
    override val guideAiTitle = "Ask your stock, approve writes"
    override val guideAiBody = "Bring any OpenAI-compatible API key for summaries, restock plans, and budgets. Every write action requires your explicit confirmation."
    override val guideAiChipKeystore = "Keystore Safe"
    override val guideAiPromptSample = "Summarize 30-day usage & restock budget"
    override val guideAiConfirmTitle = "Pending Confirmation"
    override val guideAiConfirmSub = "Inbound 2 rolls · Bambu PLA"
    override val scaleTitle = "Smart BLE Scale"
    override val scaleSubtitleDisconnected = "Disconnected · Demo ready"
    override val scaleSubtitleScanning = "Scanning for scales…"
    override val scaleSubtitleConnecting = "Connecting…"
    override val scaleSubtitleConnected = "Live BLE connected"
    override val scaleSubtitleDemo = "Demo Mode (Simulated)"
    override val scaleEntryTitle = "Smart BLE Scale"
    override val scaleEntryDisconnected = "Weigh spools to auto-log usage · Tap to connect or demo"
    override val scaleEntryDemo = "Demo simulator active · Tap to open live sync"
    override val scaleEntryOpen = "Open"
    override val scaleSettingsTitle = "Smart BLE Scale"
    override val scaleSettingsDesc = "Ultra-low-cost ESP32-C3 + HX711 scale with remote tare, 2-step calibration & spool tare memory"
    override val scaleSettingsLastPrefix = "Last paired: "
    override val scaleStatusStable = "Stable"
    override val scaleStatusSettling = "Settling…"
    override val scaleStatusOffline = "Offline"
    override val scaleGrossLabel = "Gross"
    override val scaleTareLabel = "Spool Tare"
    override val scaleNetLabel = "Net Filament"
    override val scaleBtnTare = "Tare"
    override val scaleBtnCalibrate = "Calibrate"
    override val scaleBtnScan = "Scan Scales"
    override val scaleBtnStopScan = "Stop Scan"
    override val scaleBtnDisconnect = "Disconnect"
    override val scaleBtnDemo = "Demo Mode (No Hardware)"
    override val scaleBtnExitDemo = "Exit Demo"
    override val scaleBtnReconnect = "Reconnect Last"
    override val scaleShowAllBle = "Show all BLE devices"
    override val scaleDevicesHeader = "Discovered Devices"
    override val scaleNoDevicesYet = "No MM-Scale found yet. Power on your scale or launch Demo Mode below."
    override val scaleDemoPanelTitle = "Simulator Control"
    override val scaleDemoPanelHint = "Slide or tap presets to simulate placing a spool (~0.5s settling)"
    override val scalePickRollTitle = "Select a roll to weigh"
    override val scalePickRollEmpty = "No roll selected"
    override val scalePickRollHint = "Pick by color, brand, or material"
    override val scaleChangeRoll = "Change"
    override val scaleTareCardTitle = "Empty Spool Tare"
    override val scaleTareUseCurrent = "Use live weight"
    override val scaleTarePresetZero = "0 g Tared"
    override val scaleTareInputLabel = "Custom tare (g)"
    override val scaleRememberedForSpool = "Saved for this spool type"
    override val scaleRememberedFromInbound = "Locked from check-in gross weight"
    override fun scaleInboundGrossBadge(grossGrams: Int, tareGrams: Int) =
        "Check-in gross $grossGrams g · Locked tare $tareGrams g"
    override fun scaleGrossDiffLine(currentGross: Int, initialGross: Int): String {
        val diff = currentGross - initialGross
        val sign = if (diff > 0) "+" else ""
        return "Live gross $currentGross g (vs check-in $initialGross g: $sign$diff g)"
    }
    override val inboundGrossLabel = "Check-in Gross (Spool + Filament)"
    override val inboundGrossPlaceholder = "Optional · read from scale (g)"
    override val inboundGrossInlinePlaceholder = "Gross wt. w/ spool (g)"
    override fun inboundTareShortChip(tareGrams: Int) = "Tare $tareGrams g"
    override fun inboundGrossMinChip(minGrams: Int) = "≥ $minGrams g"
    override fun inboundGrossDerivedHint(tareGrams: Int) =
        "Auto-locked spool tare: $tareGrams g for future weighing"
    override fun inboundGrossTooLowHint(minGrams: Int) =
        "Gross must be ≥ net weight ($minGrams g) including the spool"
    override fun inboundScaleUseLive(grossGrams: Int) = "Use $grossGrams g"
    override val inboundScaleConnect = "BLE Scale"
    override val labelInboundGross = "Check-in Gross"
    override val scaleBookLabel = "Book Stock"
    override val scaleMeasuredNetLabel = "Measured Net"
    override val scaleClampedWarning = "Net exceeds roll capacity; clamped to full weight"
    override val scaleModeNoChange = "Matches book stock, nothing to sync"
    override fun scaleSyncConsumeCta(grams: Int) = "Sync -$grams g Usage"
    override fun scaleSyncEmptyCta(grams: Int) = "Log $grams g & Mark Empty"
    override fun scaleSyncCalibrateCta(netGrams: Int) = "Calibrate Stock to $netGrams g"
    override val scaleSyncNeedRoll = "Select a roll first"
    override val scaleSyncNeedDevice = "Connect a scale or start Demo Mode"
    override val scaleSessionHistoryTitle = "This Session"
    override val scaleCalibrateTitle = "2-Step Calibration"
    override val scaleCalibrateStep1 = "1. Clear the platter and tap Tare to set zero."
    override val scaleCalibrateStep2 = "2. Place a known weight (e.g. 500 g bottle or 1000 g new roll), enter grams, and save."
    override val scaleCalibrateWeightLabel = "Known weight (g)"
    override val scaleCalibrateSave = "Save Calibration"
    override val scaleCalibrateReset = "Reset Calibration"
    override val scaleGuideTitle = "Hardware & Pairing Guide"
    override val scaleGuideBody = "Pairs with the open-source ESP32-C3 + YZC-131 5kg + HX711 BLE scale for end-to-end weight tracking:\n\n1. Check-in gross weighing: weigh the full new roll (filament + spool) to automatically lock exact spool tare.\n2. Consume weighing: place the spool back on the scale after printing—net remaining and grams used compute automatically.\n3. All manual check-in, consume, adjust, delete, and undo flows remain intact."
    override val aiButtonLabel = "AI"
    override val aiTitle = "AI Assistant"
    override val aiSubtitleUnconfigured = "API Key not set"
    override val aiUnconfiguredTitle = "Configure your AI API Key"
    override val aiUnconfiguredBody = "Works with DeepSeek, OpenAI, Qwen, Gemini, SiliconFlow, Zhipu, or any OpenAI-compatible HTTPS endpoint. Your key is encrypted locally via Android Keystore and never committed or exported to .mmbak backups."
    override val aiConfigureNow = "Configure API Key"
    override val aiWelcomeTitle = "How can I help?"
    override val aiWelcomeBody = "I can inspect your stock, consumption, and prices for summaries or restocking advice. Any write action always asks for your confirmation first."
    override val aiPromptSummaryTitle = "Stock & Usage Summary"
    override val aiPromptSummaryText = "Summarize my current inventory and my consumption and cost over the last 30 days."
    override val aiPromptRestockTitle = "Restocking Advice"
    override val aiPromptRestockText = "Based on my 30-day usage rate, current stock, and purchase prices, recommend what to restock next and estimate the budget."
    override val aiPromptConsumeTitle = "Log Consumption"
    override val aiPromptConsumeText = "Show my rolls currently in use so I can log a filament consumption."
    override val aiPromptInboundTitle = "Batch Inbound"
    override val aiPromptInboundText = "Help me prepare a new filament inbound batch. Ask for the spec, color, rolls, and price, then show a confirmation card."
    override val aiInputPlaceholder = "Ask about stock, restock, or request an action…"
    override val aiSend = "Send"
    override val aiStop = "Stop"
    override val aiClearChatTitle = "Clear Chat History"
    override val aiClearChatBody = "This clears saved AI chat messages on this device. Your warehouse data and API Key stay untouched."
    override val aiConfirmAction = "Confirm & Run"
    override val aiCancelAction = "Cancel"
    override val aiRiskNormal = "Needs confirmation"
    override val aiRiskDestructive = "Destructive"
    override val aiActionExecuted = "Executed"
    override val aiActionCancelled = "Cancelled"
    override val aiActionFailed = "Failed"
    override val aiActionExecuting = "Running…"
    override fun aiBatchPendingHeader(count: Int) = "$count actions awaiting confirmation"
    override val aiConfirmAll = "Confirm All"
    override val aiCancelAll = "Cancel All"
    override val aiBatchRunning = "Running batch…"
    override val aiNewChat = "New Chat"
    override val aiHistoryTitle = "Chat History"
    override val aiHistoryEmpty = "No saved conversations yet"
    override val aiClearAllHistory = "Clear All"
    override val aiClearAllHistoryTitle = "Clear All History"
    override val aiClearAllHistoryBody = "Deletes all saved AI conversations on this device. Warehouse data and your API Key remain untouched."
    override fun aiMessageCount(count: Int) = "$count msg${if (count == 1) "" else "s"}"
    override val aiCurrentSessionTag = "Active"
    override val aiDefaultSessionTitle = "New Chat"
    override val aiFetchModels = "Fetch Models"
    override val aiFetchingModels = "Fetching…"
    override val aiSuggestedModelsLabel = "Quick pick model"
    override val aiSettingsTitle = "AI Assistant"
    override val aiSettingsSubtitleUnconfigured = "Bring your own API key · Encrypted locally"
    override val aiSettingsSecurityNote = "Your API Key is encrypted with Android Keystore in private storage. It is never included in source code, APKs, .mmbak backups, or cloud backups."
    override val aiOpenAssistant = "Open AI"
    override val aiConfigure = "Configure"
    override val aiProviderLabel = "Provider Preset"
    override val aiBaseUrlLabel = "API Base URL (HTTPS only)"
    override val aiModelLabel = "Model Name"
    override val aiApiKeyLabel = "API Key"
    override val aiApiKeyKeepHint = "Leave blank to keep the currently saved key"
    override val aiApiKeyPlaceholder = "Paste your API Key"
    override val aiCustomInstructionLabel = "Custom Instructions (Optional)"
    override val aiCustomInstructionPlaceholder = "e.g. Plan restocking for 45 days of supply…"
    override val aiTestConnection = "Test Connection"
    override val aiTestingConnection = "Testing…"
    override val aiTestSuccess = "Connected"
    override val aiSaveConfig = "Save Settings"
    override val aiClearKey = "Clear Key"
    override val aiKeyCleared = "Saved API Key cleared"
    override val aiConfigSaved = "AI settings saved"
}

fun resolveAppStrings(language: AppLanguage): AppStrings = when (language) {
    AppLanguage.ZH -> ZhStrings
    AppLanguage.EN -> EnStrings
    AppLanguage.SYSTEM -> {
        val code = Locale.getDefault().language
        if (code.startsWith("en", ignoreCase = true)) EnStrings else ZhStrings
    }
}

val LocalAppStrings = staticCompositionLocalOf<AppStrings> { ZhStrings }

val appStrings: AppStrings
    @Composable
    @ReadOnlyComposable
    get() = LocalAppStrings.current
