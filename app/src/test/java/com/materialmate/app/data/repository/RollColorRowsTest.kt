package com.materialmate.app.data.repository

import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.RollColorEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure-JVM checks for the snapshot <-> roll_color mapping and dictionary matching. */
class RollColorRowsTest {

    private val labels = listOf(
        ColorLabelEntity(id = 3, name = "红", hex = "#E53935", code = "RD", sortOrder = 0),
        ColorLabelEntity(id = 4, name = "Gold", hex = "#D4AF37", code = "GD", sortOrder = 1),
        ColorLabelEntity(id = 5, name = "白", hex = "#FFFFFF", code = "WH", sortOrder = 2)
    )

    private val ids = RollColorRows.labelIdsByLowerName(labels)

    @Test
    fun canonicalSnapshotJoinsComponentsInParseOrder() {
        val single = RollColorRows.canonical("红", "#E53935", "#E53935")
        assertEquals("红", single.name)
        assertEquals("#E53935", single.hex)
        assertEquals("#E53935", single.hexes)
        assertEquals(1, single.hexCount)

        val multi = RollColorRows.canonical(" 红 / gold ", "#E53935|#D4AF37", "#E53935")
        assertEquals("红/gold", multi.name)
        assertEquals("#E53935", multi.hex)
        assertEquals("#E53935|#D4AF37", multi.hexes)
        assertEquals(2, multi.hexCount)
    }

    @Test
    fun singleDictionaryColorGetsOneZeroBasedRowWithLabelId() {
        val rows = RollColorRows.build("item-1", "红", "#E53935", "#E53935", ids)
        assertEquals(
            listOf(RollColorEntity(itemId = "item-1", position = 0, name = "红", hex = "#E53935", colorLabelId = 3)),
            rows
        )
    }

    @Test
    fun multiColorGetsOneRowPerComponentInPositionOrder() {
        val rows = RollColorRows.build("item-2", "红/Gold", "#E53935|#D4AF37", "#E53935", ids)
        assertEquals(listOf(0, 1), rows.map { it.position })
        assertEquals(listOf("红", "Gold"), rows.map { it.name })
        assertEquals(listOf("#E53935", "#D4AF37"), rows.map { it.hex })
        assertEquals(listOf(3L, 4L), rows.map { it.colorLabelId })

        val snapshot = RollColorRows.snapshotOf(rows.reversed())
        assertEquals("红/Gold", snapshot.name)
        assertEquals("#E53935", snapshot.hex)
        assertEquals("#E53935|#D4AF37", snapshot.hexes)
    }

    @Test
    fun dictionaryMatchIsCaseInsensitiveAndUnknownCustomColorsStayUnlinked() {
        val mixed = RollColorRows.build("item-3", "GOLD/梦蓝/白", "#D4AF37|#123456|#FFFFFF", "#D4AF37", ids)
        assertEquals(listOf("GOLD", "梦蓝", "白"), mixed.map { it.name })
        assertEquals(listOf(4L, null, 5L), mixed.map { it.colorLabelId })
        // The original display name/case is preserved in the snapshot rows.
        assertEquals("GOLD/梦蓝/白", RollColorRows.snapshotOf(mixed).name)
        assertEquals("#D4AF37|#123456|#FFFFFF", RollColorRows.snapshotOf(mixed).hexes)

        val custom = RollColorRows.build("item-4", "梦蓝", "#123456", "#123456", ids).single()
        assertNull(custom.colorLabelId)
        assertEquals("梦蓝", custom.name)
        assertEquals("#123456", custom.hex)
    }

    @Test
    fun legacyBlankHexesFallsBackToPrimaryHexLikeColorSpec() {
        val rows = RollColorRows.build("item-5", "红", "", "#E53935", ids)
        assertEquals(listOf(RollColorEntity(itemId = "item-5", position = 0, name = "红", hex = "#E53935", colorLabelId = 3)), rows)
    }
}
