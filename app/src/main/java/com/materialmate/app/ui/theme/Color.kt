package com.materialmate.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 材小管「精致工坊工具风（Tactile Workshop）」统一色板。
 *
 * 设计原则：
 * - 延续「松绿主色 + 暖赭辅色 + 微暖石墨中性底」品牌基因；
 * - 浅色模式以极淡工坊灰画布 (#F3F6F5) 托起纯净白卡 (#FFFFFF)，减少满屏 1dp 线框感；
 * - 深色模式以阶梯式深岩灰 (surfaceContainerLowest..Highest) 建立克制层级；
 * - 浅色 / 深色两套色板的全部 Material 3 角色显式赋值，禁止回退基线紫。
 */

// ── 品牌主色：松绿（浅色）────────────────────────────────────────
val BrandPrimaryLight = Color(0xFF00676B)
val BrandOnPrimaryLight = Color(0xFFFFFFFF)
val BrandPrimaryContainerLight = Color(0xFFC4EAE7)
val BrandOnPrimaryContainerLight = Color(0xFF002021)

val BrandSecondaryLight = Color(0xFF476262)
val BrandOnSecondaryLight = Color(0xFFFFFFFF)
val BrandSecondaryContainerLight = Color(0xFFD2ECEA)
val BrandOnSecondaryContainerLight = Color(0xFF052020)

// ── 品牌辅色：暖赭（浅色，用于趋势警示 / 纸盘暖调点缀）──────────
val BrandTertiaryLight = Color(0xFF8C4E22)
val BrandOnTertiaryLight = Color(0xFFFFFFFF)
val BrandTertiaryContainerLight = Color(0xFFFDE4D0)
val BrandOnTertiaryContainerLight = Color(0xFF331800)

// ── 中性色：工坊灰（浅色）────────────────────────────────────────
val NeutralBackgroundLight = Color(0xFFF3F6F5)
val NeutralOnBackgroundLight = Color(0xFF141B1A)
val NeutralSurfaceLight = Color(0xFFFFFFFF)
val NeutralOnSurfaceLight = Color(0xFF141B1A)
val NeutralSurfaceVariantLight = Color(0xFFE7EEED)
val NeutralOnSurfaceVariantLight = Color(0xFF4B5857)
val NeutralOutlineLight = Color(0xFF73807F)
val NeutralOutlineVariantLight = Color(0xFFD4DFDE)
val NeutralSurfaceTintLight = Color(0xFF00676B)
val NeutralInverseSurfaceLight = Color(0xFF212A29)
val NeutralInverseOnSurfaceLight = Color(0xFFF0F4F3)
val NeutralInversePrimaryLight = Color(0xFF73DCE0)

val NeutralSurfaceContainerLowestLight = Color(0xFFFFFFFF)
val NeutralSurfaceContainerLowLight = Color(0xFFF7FAF9)
val NeutralSurfaceContainerLight = Color(0xFFEDF2F1)
val NeutralSurfaceContainerHighLight = Color(0xFFE6ECEB)
val NeutralSurfaceContainerHighestLight = Color(0xFFDFE6E5)
val NeutralSurfaceDimLight = Color(0xFFD6DDDC)
val NeutralSurfaceBrightLight = Color(0xFFF7FAF9)

val ErrorLight = Color(0xFFC62828)
val ErrorOnLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val ErrorOnContainerLight = Color(0xFF410002)
val ScrimLight = Color(0xFF000000)

// ── 品牌主色：松绿（深色）────────────────────────────────────────
val BrandPrimaryDark = Color(0xFF6EDAE0)
val BrandOnPrimaryDark = Color(0xFF00373A)
val BrandPrimaryContainerDark = Color(0xFF064F54)
val BrandOnPrimaryContainerDark = Color(0xFFC4EAE7)

val BrandSecondaryDark = Color(0xFFB0CCCB)
val BrandOnSecondaryDark = Color(0xFF1A3535)
val BrandSecondaryContainerDark = Color(0xFF274242)
val BrandOnSecondaryContainerDark = Color(0xFFD2ECEA)

// ── 品牌辅色：暖赭（深色）────────────────────────────────────────
val BrandTertiaryDark = Color(0xFFF5B87F)
val BrandOnTertiaryDark = Color(0xFF492403)
val BrandTertiaryContainerDark = Color(0xFF5D320E)
val BrandOnTertiaryContainerDark = Color(0xFFFDE4D0)

// ── 中性色：深岩灰（深色）────────────────────────────────────────
val NeutralBackgroundDark = Color(0xFF0E1312)
val NeutralOnBackgroundDark = Color(0xFFE2E8E7)
val NeutralSurfaceDark = Color(0xFF161D1C)
val NeutralOnSurfaceDark = Color(0xFFE2E8E7)
val NeutralSurfaceVariantDark = Color(0xFF252F2E)
val NeutralOnSurfaceVariantDark = Color(0xFFAAB8B7)
val NeutralOutlineDark = Color(0xFF7E8D8C)
val NeutralOutlineVariantDark = Color(0xFF2C3635)
val NeutralSurfaceTintDark = Color(0xFF6EDAE0)
val NeutralInverseSurfaceDark = Color(0xFFE2E8E7)
val NeutralInverseOnSurfaceDark = Color(0xFF1A2221)
val NeutralInversePrimaryDark = Color(0xFF00676B)

val NeutralSurfaceContainerLowestDark = Color(0xFF0A0E0D)
val NeutralSurfaceContainerLowDark = Color(0xFF141B1A)
val NeutralSurfaceContainerDark = Color(0xFF1B2322)
val NeutralSurfaceContainerHighDark = Color(0xFF232C2B)
val NeutralSurfaceContainerHighestDark = Color(0xFF2C3635)
val NeutralSurfaceDimDark = Color(0xFF0E1312)
val NeutralSurfaceBrightDark = Color(0xFF343F3E)

val ErrorDark = Color(0xFFFFB4AB)
val ErrorOnDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val ErrorOnContainerDark = Color(0xFFFFDAD6)
val ScrimDark = Color(0xFF000000)
