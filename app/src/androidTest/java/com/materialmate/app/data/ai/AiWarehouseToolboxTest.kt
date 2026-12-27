package com.materialmate.app.data.ai

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.repository.ConsumeQueryRepository
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.StatsRepository
import com.materialmate.app.data.repository.StockEventRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiWarehouseToolboxTest {

    private lateinit var db: AppDatabase
    private lateinit var toolbox: AiWarehouseToolbox

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = AppDatabase.buildInMemory(ctx)
        runBlocking {
            val dict = DictionaryRepository(db.dictionaryDao(), db.inventoryDao(), db.spoolDao(), db)
            val spoolRepo = SpoolRepository(db)
            val inventoryRepo = InventoryRepository(db.inventoryDao(), db.consumptionLogDao(), db, spoolRepo)
            val statsRepo = StatsRepository(db.statsDao())
            val consumeQueryRepo = ConsumeQueryRepository(db)
            toolbox = AiWarehouseToolbox(db, inventoryRepo, spoolRepo, dict, statsRepo, consumeQueryRepo)
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun endToEndReadAndConfirmedWriteFlowWorksWithRealRoom() = runBlocking {
        // 1. List dictionaries
        val dictRes = toolbox.executeReadTool(AiToolCall("d1", AiToolRegistry.TOOL_LIST_DICTIONARIES, "{}"))
        assertTrue(dictRes.jsonPayload.contains("拓竹"))

        // 2. Inbound 1 roll with NEW_OEM spool (prepare -> approve)
        val inboundArgs = AiJson.stringify(
            mapOf(
                "brand_name" to "拓竹",
                "type_name" to "PLA",
                "subtype_name" to "Basic",
                "color_names" to listOf("黑"),
                "unit_weight_grams" to 1000,
                "roll_count" to 1,
                "total_price_yuan" to 59.0,
                "spool_mode" to "NEW_OEM"
            )
        )
        val inboundPrep = toolbox.prepareMutation(AiToolCall("i1", AiToolRegistry.TOOL_INBOUND_MATERIALS, inboundArgs))
        assertTrue(inboundPrep is MutationPreparation.Ready)
        val inboundExec = toolbox.executeApprovedMutation((inboundPrep as MutationPreparation.Ready).action)
        assertTrue(inboundExec.success)

        // 3. Search rolls & grab ticket number
        val searchRes = toolbox.executeReadTool(
            AiToolCall("s1", AiToolRegistry.TOOL_SEARCH_INVENTORY_ROLLS, """{"query":"PLA"}""")
        )
        val rolls = AiJson.parseObject(searchRes.jsonPayload).arr("rolls")!!
        assertEquals(1, rolls.size)
        val ticketNo = (rolls[0] as Map<*, *>).str("ticket_no")!!

        // 4. Add consumption (150g)
        val consumeArgs = AiJson.stringify(mapOf("ticket_no" to ticketNo, "grams" to 150))
        val consumePrep = toolbox.prepareMutation(AiToolCall("c1", AiToolRegistry.TOOL_ADD_CONSUMPTION, consumeArgs))
        assertTrue(consumePrep is MutationPreparation.Ready)
        val consumeExec = toolbox.executeApprovedMutation((consumePrep as MutationPreparation.Ready).action)
        assertTrue(consumeExec.success)

        // 5. Verify inventory overview & consumption summary reflect 850g left and 150g used
        val overview = AiJson.parseObject(
            toolbox.executeReadTool(AiToolCall("o1", AiToolRegistry.TOOL_GET_INVENTORY_OVERVIEW, "{}")).jsonPayload
        )
        assertEquals(850, overview.int("total_remaining_grams"))

        val summary = AiJson.parseObject(
            toolbox.executeReadTool(
                AiToolCall("u1", AiToolRegistry.TOOL_GET_CONSUMPTION_SUMMARY, """{"range":"30d"}""")
            ).jsonPayload
        )
        assertEquals(150, summary.int("total_grams"))

        // 6. Delete roll (keeping spool)
        val delPrep = toolbox.prepareMutation(
            AiToolCall("del1", AiToolRegistry.TOOL_DELETE_MATERIAL_ROLL, AiJson.stringify(mapOf("ticket_no" to ticketNo, "delete_bound_spool" to false)))
        )
        assertTrue(delPrep is MutationPreparation.Ready)
        assertTrue((delPrep as MutationPreparation.Ready).action.isDestructive)
        val delExec = toolbox.executeApprovedMutation(delPrep.action)
        assertTrue(delExec.success)

        val overviewAfter = AiJson.parseObject(
            toolbox.executeReadTool(AiToolCall("o2", AiToolRegistry.TOOL_GET_INVENTORY_OVERVIEW, "{}")).jsonPayload
        )
        assertEquals(0, overviewAfter.int("active_rolls"))
        assertEquals(1, overviewAfter.obj("spools")!!.int("available"))

        // 7. Verify stock_event ledger stays consistent
        assertTrue(StockEventRepository(db).verify().ok)
    }
}
