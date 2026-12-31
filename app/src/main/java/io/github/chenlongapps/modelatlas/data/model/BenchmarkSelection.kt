package io.github.chenlongapps.modelatlas.data.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** 评测总览的展示范围：按展示顺序排列的定义 ID；空列表表示未配置或不可用，回退全量。 */
interface BenchmarkSelection {
    val selectedIds: Flow<List<String>>

    companion object {
        val Unspecified: BenchmarkSelection = object : BenchmarkSelection {
            override val selectedIds: Flow<List<String>> = flowOf(emptyList())
        }
    }
}
