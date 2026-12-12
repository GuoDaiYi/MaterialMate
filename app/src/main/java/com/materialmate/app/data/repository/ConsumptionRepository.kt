package com.materialmate.app.data.repository

import com.materialmate.app.data.local.dao.ConsumptionLogDao
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import kotlinx.coroutines.flow.Flow

/**
 * 库存变更流水仓库。数据页与消耗页都订阅同一条流，保证两个页面数字一致。
 */
class ConsumptionRepository(private val dao: ConsumptionLogDao) {
    val purchases = dao.observePurchases()

    val logs: Flow<List<ConsumptionLogEntity>> = dao.observeAll()
}
