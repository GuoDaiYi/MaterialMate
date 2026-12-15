package com.materialmate.app.ui.consume

import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.MaterialStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsumeQuickPickTest {

    private fun roll(
        id: String,
        brand: String,
        type: String,
        color: String,
        hex: String,
        remaining: Int = 800,
        status: MaterialStatus = MaterialStatus.IN_USE
    ) = ConsumableRoll(
        item = InventoryItemEntity(
            id = id,
            ticketNo = "261215-$id-PLA-Basic-01",
            brandName = brand,
            typeName = type,
            subtypeName = "Basic",
            colorName = color,
            colorHex = hex,
            colorHexes = hex,
            unitWeightGrams = 1000,
            remainingGrams = remaining,
            unitPriceCents = 2500,
            inboundDate = "2026-12-15",
            note = "",
            status = status.storageValue,
            createdAt = 1
        ),
        spool = null,
        shortNumber = "#01"
    )

    private val rolls = listOf(
        roll("a", "拓竹", "PLA", "红", "#E53935"),
        roll("b", "拓竹", "PLA", "白", "#FFFFFF", remaining = 1000, status = MaterialStatus.UNOPENED),
        roll("c", "三绿", "PETG", "红", "#E53935", remaining = 600)
    )

    @Test
    fun emptyPickIsInactiveAndDoesNotFilterAnything() {
        val pick = QuickPick()
        assertFalse(pick.isActive)
        assertTrue(rolls.all(pick::matches))
    }

    @Test
    fun picksCombineAcrossDimensions() {
        val byColor = QuickPick(color = "红")
        assertEquals(listOf("a", "c"), rolls.filter(byColor::matches).map { it.item.id })

        val byColorAndBrand = byColor.copy(brand = "拓竹")
        assertEquals(listOf("a"), rolls.filter(byColorAndBrand::matches).map { it.item.id })

        val byType = QuickPick(typeName = "PETG")
        assertEquals(listOf("c"), rolls.filter(byType::matches).map { it.item.id })
    }

    @Test
    fun colorOptionsCountOnlyRollsMatchingOtherChosenDimensions() {
        val allColors = quickOptions(rolls, QuickDimension.COLOR, QuickPick())
        assertEquals(mapOf("红" to 2, "白" to 1), allColors.associate { it.label to it.count })
        // 数量多的排前面
        assertEquals("红", allColors.first().label)
        assertEquals(listOf("#E53935"), allColors.first().hexes)

        val underBambu = quickOptions(rolls, QuickDimension.COLOR, QuickPick(brand = "拓竹"))
        assertEquals(mapOf("红" to 1, "白" to 1), underBambu.associate { it.label to it.count })

        // 当前选中的颜色不会把自己从颜色列表里筛掉，用户可以直接改选另一个颜色
        val underRed = quickOptions(rolls, QuickDimension.COLOR, QuickPick(color = "红"))
        assertEquals(mapOf("红" to 2, "白" to 1), underRed.associate { it.label to it.count })
    }

    @Test
    fun brandAndTypeOptionsFollowTheOtherSelections() {
        val brands = quickOptions(rolls, QuickDimension.BRAND, QuickPick())
        assertEquals(mapOf("拓竹" to 2, "三绿" to 1), brands.associate { it.label to it.count })

        val brandsForRed = quickOptions(rolls, QuickDimension.BRAND, QuickPick(color = "红"))
        assertEquals(mapOf("拓竹" to 1, "三绿" to 1), brandsForRed.associate { it.label to it.count })
        assertTrue(brandsForRed.all { it.hexes.isEmpty() })

        val typesForBambuRed = quickOptions(rolls, QuickDimension.TYPE, QuickPick(brand = "拓竹", color = "红"))
        assertEquals(mapOf("PLA" to 1), typesForBambuRed.associate { it.label to it.count })

        val typesForRed = quickOptions(rolls, QuickDimension.TYPE, QuickPick(color = "红"))
        assertEquals(mapOf("PLA" to 1, "PETG" to 1), typesForRed.associate { it.label to it.count })
    }

    @Test
    fun everyOptionOfferedByThePanelLeadsToAtLeastOneCandidate() {
        val picks = listOf(
            QuickPick(),
            QuickPick(color = "红"),
            QuickPick(brand = "拓竹"),
            QuickPick(typeName = "PLA")
        )
        picks.forEach { pick ->
            QuickDimension.entries.forEach { dimension ->
                quickOptions(rolls, dimension, pick).forEach { option ->
                    val next = when (dimension) {
                        QuickDimension.COLOR -> pick.copy(color = option.label)
                        QuickDimension.BRAND -> pick.copy(brand = option.label)
                        QuickDimension.TYPE -> pick.copy(typeName = option.label)
                    }
                    assertTrue(
                        "option ${dimension.label}/${option.label} under $pick must match a roll",
                        rolls.any(next::matches)
                    )
                }
            }
        }
    }

    @Test
    fun singleMatchOnlyWhenAConditionIsActiveAndExactlyOneRollMatches() {
        assertNull(QuickPick().singleMatch(rolls))
        assertEquals("b", QuickPick(color = "白").singleMatch(rolls)?.item?.id)
        assertEquals("c", QuickPick(brand = "三绿").singleMatch(rolls)?.item?.id)
        assertNull(QuickPick(color = "红").singleMatch(rolls))
        assertNull(QuickPick(color = "金").singleMatch(rolls))
    }
}
