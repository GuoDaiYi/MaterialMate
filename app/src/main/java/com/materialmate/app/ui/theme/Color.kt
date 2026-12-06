package com.materialmate.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 全应用统一色板。
 *
 * 规则：
 * - 只有一套品牌色（松绿），承担「可交互 / 强调」语义；
 * - 辅色（暖赭）仅用于与主色互补的次级强调，不参与大面积填充；
 * - 中性色为石墨灰系，卡片一律「白底 + 描边」，区块底色一律 surfaceVariant；
 * - 浅色 / 深色两套色板的每个角色都必须显式给出，禁止使用 Material 3 基线紫色回退，
 *   否则描边、下拉菜单、对话框底色会与品牌色打架。
 */

// ── 品牌主色：松绿 ──────────────────────────────────────────────
val BrandPrimaryLight = Color(0xFF00696D)
val BrandOnPrimaryLight = Color(0xFFFFFFFF)
val BrandPrimaryContainerLight = Color(0xFFB9DFDB)
val BrandOnPrimaryContainerLight = Color(0xFF00201F)

val BrandSecondaryLight = Color(0xFF4A6363)
val BrandOnSecondaryLight = Color(0xFFFFFFFF)
val BrandSecondaryContainerLight = Color(0xFFCCE8E7)
val BrandOnSecondaryContainerLight = Color(0xFF051F1F)

// ── 品牌辅色：暖赭（与松绿互补，呼应线材纸盘质感）─────────────
val BrandTertiaryLight = Color(0xFF7A4B28)
val BrandOnTertiaryLight = Color(0xFFFFFFFF)
val BrandTertiaryContainerLight = Color(0xFFFFDCC2)
val BrandOnTertiaryContainerLight = Color(0xFF2C1600)

// ── 中性色：石墨灰（浅色）───────────────────────────────────────
val NeutralBackgroundLight = Color(0xFFF5F9F8)
val NeutralOnBackgroundLight = Color(0xFF161B1A)
val NeutralSurfaceLight = Color(0xFFFFFFFF)
val NeutralOnSurfaceLight = Color(0xFF161B1A)
val NeutralSurfaceVariantLight = Color(0xFFE4EDEC)
val NeutralOnSurfaceVariantLight = Color(0xFF3F4B4A)
val NeutralOutlineLight = Color(0xFF6F7979)
val NeutralOutlineVariantLight = Color(0xFFC9D6D5)
val NeutralSurfaceTintLight = Color(0xFF00696D)
val NeutralInverseSurfaceLight = Color(0xFF2B3231)
val NeutralInverseOnSurfaceLight = Color(0xFFECF1F0)
val NeutralInversePrimaryLight = Color(0xFF6FD9DE)

val NeutralSurfaceContainerLowestLight = Color(0xFFFFFFFF)
val NeutralSurfaceContainerLowLight = Color(0xFFF2F7F6)
val NeutralSurfaceContainerLight = Color(0xFFECF2F1)
val NeutralSurfaceContainerHighLight = Color(0xFFE6ECEB)
val NeutralSurfaceContainerHighestLight = Color(0xFFE0E7E6)
val NeutralSurfaceDimLight = Color(0xFFD5DBDA)
val NeutralSurfaceBrightLight = Color(0xFFF5F9F8)

val ErrorLight = Color(0xFFBA1A1A)
val ErrorOnLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val ErrorOnContainerLight = Color(0xFF410002)
val ScrimLight = Color(0xFF000000)

// ── 品牌主色：松绿（深色）────────────────────────────────────────
val BrandPrimaryDark = Color(0xFF6FD9DE)
val BrandOnPrimaryDark = Color(0xFF00373A)
val BrandPrimaryContainerDark = Color(0xFF005158)
val BrandOnPrimaryContainerDark = Color(0xFFB9DFDB)

val BrandSecondaryDark = Color(0xFFB0CCCB)
val BrandOnSecondaryDark = Color(0xFF1B3534)
val BrandSecondaryContainerDark = Color(0xFF324B4B)
val BrandOnSecondaryContainerDark = Color(0xFFCCE8E7)

val BrandTertiaryDark = Color(0xFFF5B77E)
val BrandOnTertiaryDark = Color(0xFF4A2503)
val BrandTertiaryContainerDark = Color(0xFF6B3A12)
val BrandOnTertiaryContainerDark = Color(0xFFFFDCC2)

// ── 中性色：石墨灰（深色）────────────────────────────────────────
val NeutralBackgroundDark = Color(0xFF101413)
val NeutralOnBackgroundDark = Color(0xFFDEE4E3)
val NeutralSurfaceDark = Color(0xFF171D1C)
val NeutralOnSurfaceDark = Color(0xFFDEE4E3)
val NeutralSurfaceVariantDark = Color(0xFF2E3736)
val NeutralOnSurfaceVariantDark = Color(0xFFB6C2C1)
val NeutralOutlineDark = Color(0xFF8A9695)
val NeutralOutlineVariantDark = Color(0xFF3A4342)
val NeutralSurfaceTintDark = Color(0xFF6FD9DE)
val NeutralInverseSurfaceDark = Color(0xFFDEE4E3)
val NeutralInverseOnSurfaceDark = Color(0xFF2B3231)
val NeutralInversePrimaryDark = Color(0xFF00696D)

val NeutralSurfaceContainerLowestDark = Color(0xFF0B100F)
val NeutralSurfaceContainerLowDark = Color(0xFF171D1C)
val NeutralSurfaceContainerDark = Color(0xFF1B2221)
val NeutralSurfaceContainerHighDark = Color(0xFF252C2B)
val NeutralSurfaceContainerHighestDark = Color(0xFF303736)
val NeutralSurfaceDimDark = Color(0xFF101413)
val NeutralSurfaceBrightDark = Color(0xFF3B4241)

val ErrorDark = Color(0xFFFFB4AB)
val ErrorOnDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val ErrorOnContainerDark = Color(0xFFFFDAD6)
val ScrimDark = Color(0xFF000000)
