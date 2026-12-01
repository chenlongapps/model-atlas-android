package io.github.chenlongapps.modelatlas.data.repository

import io.github.chenlongapps.modelatlas.data.model.ModelSummary
import io.github.chenlongapps.modelatlas.data.model.ModelDetail
import io.github.chenlongapps.modelatlas.data.local.readWhenRequested
import kotlinx.coroutines.flow.Flow

interface ModelRepository {
    fun observeModels(): Flow<List<ModelSummary>>

    /** 只读调用可跳过旧缓存的评测关联修复。 */
    fun observeModelDetail(id: String, reconcileBenchmarks: Boolean = true): Flow<ModelDetail?>

    fun observeCompareDetail(id: String, requested: Flow<Boolean>): Flow<ModelDetail?> =
        observeModelDetail(id).readWhenRequested(requested)

    suspend fun hasLocalCatalog(): Boolean

    /** 主动获取最新目录并在内容变化时原子提交；并发调用共用在途结果，返回是否更新，失败不写入部分数据。 */
    suspend fun refresh(): Boolean
}
